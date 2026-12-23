package no.novari.flyt.catalog

import com.sun.net.httpserver.HttpServer
import no.novari.flyt.catalog.configuration.ConfigurationRepository
import no.novari.flyt.catalog.configuration.model.configuration.entities.Configuration
import no.novari.flyt.catalog.configuration.model.configuration.entities.ObjectMapping
import no.novari.flyt.catalog.discovery.IntegrationMetadataRepository
import no.novari.flyt.catalog.discovery.model.entities.IntegrationMetadata
import no.novari.flyt.catalog.integration.api.dto.IntegrationDto
import no.novari.flyt.catalog.integration.api.dto.IntegrationPageResponse
import no.novari.flyt.catalog.integration.persistence.IntegrationRepository
import no.novari.flyt.catalog.integration.persistence.entity.Integration
import no.novari.flyt.security.SourceApplication
import no.novari.flyt.security.UserRole
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.whenever
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.context.TestPropertySource
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.web.client.RestClient
import org.springframework.web.client.body
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.InetAddress
import java.net.InetSocketAddress
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import javax.sql.DataSource

/**
 * Runs the frontend's route, `/api/intern`, through the real user chain from flyt-security-starter and the real
 * `FlytAccess`. Only the token decoding is mocked; the chain still checks the user claims. A local HTTP server stands
 * in for NAM's token endpoint and for authorization-service's
 * `GET /api/intern-klient/authorization/users/{objectIdentifier}/source-application-ids` (FFS-2429).
 *
 * Goes over real HTTP, because MockMvc does not forward errors to `/error`.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(
    properties = [
        "novari.flyt.security.user.audience=$FRONTEND_CLIENT_ID",
        "fint.org-id=$TENANT_ORG_ID",
    ],
)
class InternalApiSecurityIntegrationTest : CatalogIntegrationTest() {
    @LocalServerPort
    var port: Int = 0

    @Autowired
    private lateinit var integrationRepository: IntegrationRepository

    @Autowired
    private lateinit var configurationRepository: ConfigurationRepository

    @Autowired
    private lateinit var integrationMetadataRepository: IntegrationMetadataRepository

    @Autowired
    @Qualifier("integrationDataSource")
    private lateinit var integrationDataSource: DataSource

    private val savedConfigurations = mutableListOf<Configuration>()
    private val savedMetadataIds = mutableListOf<Long>()

    @MockitoBean
    lateinit var jwtDecoder: JwtDecoder

    private val saved = mutableListOf<Integration>()

    @BeforeEach
    fun setUp() {
        AuthorizationServiceStub.reset()
        saved += integration(ACCESSIBLE_SOURCE_APPLICATION_ID)
        saved += integration(OTHER_SOURCE_APPLICATION_ID)
    }

    @AfterEach
    fun tearDown() {
        configurationRepository.deleteAll(savedConfigurations.filter { configurationRepository.existsById(it.id!!) })
        savedConfigurations.clear()
        integrationMetadataRepository.deleteAllByIdInBatch(savedMetadataIds)
        savedMetadataIds.clear()
        // With SQL, since JPA cannot load an integration whose source application is NULL.
        saved.forEach { JdbcTemplate(integrationDataSource).update("delete from integration where id = ?", it.id) }
        saved.clear()
    }

    @Test
    fun `lists only integrations from the source applications authorization-service gives the user`() {
        val objectIdentifier = UUID.randomUUID().toString()
        givenUserToken(objectIdentifier = objectIdentifier)
        AuthorizationServiceStub.sourceApplicationIds = "[$ACCESSIBLE_SOURCE_APPLICATION_ID]"

        val integrations =
            client()
                .get()
                .uri("/api/intern/integrasjoner?sourceApplicationId=$ACCESSIBLE_SOURCE_APPLICATION_ID")
                .headers { it.setBearerAuth("token") }
                .retrieve()
                .body<List<IntegrationDto>>()

        assertThat(integrations.orEmpty().map { it.sourceApplicationId }).containsOnly(ACCESSIBLE_SOURCE_APPLICATION_ID)
        val lookup = AuthorizationServiceStub.requests.single { it.path != "/token" }
        assertThat(lookup.path)
            .isEqualTo("/api/intern-klient/authorization/users/$objectIdentifier/source-application-ids")
        assertThat(lookup.authorization).isEqualTo("Bearer $INTERNAL_TOKEN")
    }

    @Test
    fun `clears the active configuration on deactivation and allows selecting it again`() {
        val integration = saved.first()
        val configuration =
            configurationRepository
                .save(
                    Configuration(
                        integrationId = integration.id,
                        integrationMetadataId = 1L,
                        completed = true,
                        mapping = ObjectMapping(),
                    ),
                ).also { savedConfigurations += it }
        val configurationId = requireNotNull(configuration.id)
        val integrationPath = "/api/intern/integrasjoner/${integration.id}"
        val configurationLookupPath = "/api/intern-klient/integrasjoner/${integration.id}/aktiv-konfigurasjon-id"

        AuthorizationServiceStub.sourceApplicationIds = "[$ACCESSIBLE_SOURCE_APPLICATION_ID]"
        givenUserToken()
        whenever(jwtDecoder.decode("client-token")).thenReturn(
            Jwt
                .withTokenValue("client-token")
                .header("alg", "none")
                .subject("test-client")
                .audience(listOf("test-client"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build(),
        )

        val activationBody = """{"state":"ACTIVE","activeConfigurationId":$configurationId}"""
        assertThat(call(HttpMethod.PATCH, integrationPath, activationBody).first).isEqualTo(200)

        val (deactivatedStatus, _, deactivated) = call(HttpMethod.PATCH, integrationPath, "{\"state\":\"DEACTIVATED\"}")
        assertThat(deactivatedStatus).isEqualTo(200)
        val deactivatedIntegration = requireNotNull(deactivated)
        assertThat(deactivatedIntegration.path("state").asString()).isEqualTo("DEACTIVATED")
        assertThat(deactivatedIntegration.path("activeConfigurationId").isNull).isTrue()

        val (listStatus, _, listed) =
            call(HttpMethod.GET, "/api/intern/integrasjoner?sourceApplicationId=$ACCESSIBLE_SOURCE_APPLICATION_ID")
        assertThat(listStatus).isEqualTo(200)
        val listedIntegration = requireNotNull(listed).path(0)
        assertThat(listedIntegration.path("state").asString()).isEqualTo("DEACTIVATED")
        assertThat(listedIntegration.path("activeConfigurationId").isNull).isTrue()
        assertThat(call(HttpMethod.GET, configurationLookupPath, token = "client-token").first).isEqualTo(404)

        val (configurationStatus, _, previousConfiguration) =
            call(HttpMethod.GET, "/api/intern/konfigurasjoner/$configurationId")
        assertThat(configurationStatus).isEqualTo(200)
        assertThat(requireNotNull(previousConfiguration).path("completed").asBoolean()).isTrue()
        assertProblem(call(HttpMethod.PATCH, integrationPath, "{\"state\":\"ACTIVE\"}"), 422)

        val (reactivatedStatus, _, reactivated) = call(HttpMethod.PATCH, integrationPath, activationBody)
        assertThat(reactivatedStatus).isEqualTo(200)
        assertThat(requireNotNull(reactivated).path("state").asString()).isEqualTo("ACTIVE")
        val (lookupStatus, _, lookup) = call(HttpMethod.GET, configurationLookupPath, token = "client-token")
        assertThat(lookupStatus).isEqualTo(200)
        assertThat(requireNotNull(lookup).asLong()).isEqualTo(configurationId)
    }

    @Test
    fun `filters by source applications and state before fetching pages`() {
        val requestedIds = listOf(ACCESSIBLE_SOURCE_APPLICATION_ID, OTHER_SOURCE_APPLICATION_ID)
        val unselectedId = 9003L
        val expectedIds = saved.map { it.id }
        saved += integration(ACCESSIBLE_SOURCE_APPLICATION_ID, Integration.State.ACTIVE)
        saved += integration(unselectedId)
        givenUserToken()
        AuthorizationServiceStub.sourceApplicationIds = (requestedIds + unselectedId).toString()

        val pages =
            (0..1).map { page ->
                val response =
                    client()
                        .get()
                        .uri { builder ->
                            builder
                                .path("/api/intern/integrasjoner")
                                .queryParam("side", page)
                                .queryParam("antall", 1)
                                .queryParam("sorteringFelt", "state")
                                .queryParam("sorteringRetning", "ASC")
                                .queryParam("sourceApplicationIds", *requestedIds.toTypedArray())
                                .queryParam("state", Integration.State.DEACTIVATED)
                                .build()
                        }.headers { it.setBearerAuth("token") }
                        .retrieve()
                        .body<IntegrationPageResponse>()
                requireNotNull(response)
            }

        assertThat(pages.map { it.totalElements }).containsExactly(2L, 2L)
        assertThat(pages.map { it.totalPages }).containsExactly(2, 2)
        assertThat(pages.map { it.content.single().id }).containsExactlyElementsOf(expectedIds)
    }

    @Test
    fun `defaults to active first then application and latest integration name across pages`() {
        val altinn = SourceApplication.entries.single { it.displayName == "Altinn" }.id
        val digisak = SourceApplication.entries.single { it.displayName == "Digisak" }.id
        val active = Integration.State.ACTIVE

        fun addIntegration(
            sourceApplicationId: Long,
            state: Integration.State = active,
        ) = integration(sourceApplicationId, state).also { saved += it }

        val deactivated = addIntegration(altinn, Integration.State.DEACTIVATED).withDisplayName("A-melding")
        val activeDigisak = addIntegration(digisak).withDisplayName("A-melding")
        val activeAltinnLast = addIntegration(altinn).withDisplayName("Årsmelding")
        val activeAltinnFirst =
            addIntegration(altinn)
                .withDisplayName("Åtale")
                .withDisplayName("Økonomi", version = 2L)
        val activeAltinnTie = addIntegration(altinn).withDisplayName("økonomi")
        val missingMetadata = addIntegration(altinn)
        val expected =
            listOf(activeAltinnFirst, activeAltinnTie, activeAltinnLast, missingMetadata, activeDigisak, deactivated)
        givenUserToken()
        AuthorizationServiceStub.sourceApplicationIds = "[$altinn,$digisak]"

        val pages =
            (0..3).map { page ->
                val response =
                    client()
                        .get()
                        .uri("/api/intern/integrasjoner?side=$page&antall=2")
                        .headers { it.setBearerAuth("token") }
                        .retrieve()
                        .body<IntegrationPageResponse>()
                requireNotNull(response)
            }

        assertThat(pages.map { it.totalElements }).containsOnly(6L)
        assertThat(pages.map { it.totalPages }).containsOnly(3)
        assertThat(pages.last().content).isEmpty()
        assertThat(pages.flatMap { it.content }.map { it.id }).containsExactlyElementsOf(expected.map { it.id })
    }

    private fun Integration.withDisplayName(
        name: String,
        version: Long = 1L,
    ): Integration {
        val metadata =
            integrationMetadataRepository.save(
                IntegrationMetadata(
                    sourceApplicationId = sourceApplicationId,
                    sourceApplicationIntegrationId = sourceApplicationIntegrationId,
                    integrationDisplayName = name,
                    version = version,
                ),
            )
        savedMetadataIds += metadata.id
        return this
    }

    @Test
    fun `gives the same 404 for an integration the user has no access to as for an unknown id`() {
        givenUserToken()
        AuthorizationServiceStub.sourceApplicationIds = "[$ACCESSIBLE_SOURCE_APPLICATION_ID]"

        assertThat(get("/api/intern/integrasjoner/${saved.last().id}")).isEqualTo(HttpStatus.NOT_FOUND)
        assertThat(get("/api/intern/integrasjoner/${Long.MAX_VALUE}")).isEqualTo(HttpStatus.NOT_FOUND)
    }

    @Test
    fun `gives 403 when filtering on a source application the user has no access to`() {
        givenUserToken()
        AuthorizationServiceStub.sourceApplicationIds = "[$ACCESSIBLE_SOURCE_APPLICATION_ID]"

        assertThat(get("/api/intern/integrasjoner?sourceApplicationId=$OTHER_SOURCE_APPLICATION_ID"))
            .isEqualTo(HttpStatus.FORBIDDEN)
    }

    @Test
    fun `gives 503 when authorization-service fails`() {
        givenUserToken()
        AuthorizationServiceStub.status = 500

        assertThat(get("/api/intern/integrasjoner/${saved.first().id}")).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE)
        // Access is fetched before the lookup, so an unknown id does not answer differently during an outage.
        assertThat(get("/api/intern/integrasjoner/${Long.MAX_VALUE}")).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE)
        assertThat(get("/api/intern/konfigurasjoner/${Long.MAX_VALUE}")).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE)
        assertThat(get("/api/intern/value-convertings/${Long.MAX_VALUE}")).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE)
        assertThat(get("/api/intern/metadata/${Long.MAX_VALUE}/instans-metadata"))
            .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE)
    }

    @Test
    fun `rejects a token for another audience without asking authorization-service`() {
        givenUserToken(audience = "another-client")

        assertThat(get("/api/intern/integrasjoner")).isEqualTo(HttpStatus.UNAUTHORIZED)
        assertThat(AuthorizationServiceStub.requests).isEmpty()
    }

    @Test
    fun `rejects a user from another organization`() {
        givenUserToken(organizationId = "other.no")

        assertThat(get("/api/intern/integrasjoner")).isEqualTo(HttpStatus.UNAUTHORIZED)
    }

    @Test
    fun `lists and shows the history of only configurations in the user's integrations (FFS-2431)`() {
        val (own, other) = configurations()
        givenUserToken()
        AuthorizationServiceStub.sourceApplicationIds = "[$ACCESSIBLE_SOURCE_APPLICATION_ID]"

        val listed =
            client()
                .get()
                .uri("/api/intern/konfigurasjoner?side=0&antall=1000&sorteringFelt=id&sorteringRetning=ASC")
                .headers { it.setBearerAuth("token") }
                .retrieve()
                .body<JsonNode>()
        val listedIds = requireNotNull(listed)["content"].values().map { it["id"].asLong() }
        assertThat(listedIds).contains(own.id).doesNotContain(other.id)

        val history =
            client()
                .get()
                .uri("/api/intern/konfigurasjoner/history?page=0&size=1000")
                .headers { it.setBearerAuth("token") }
                .retrieve()
                .body<JsonNode>()
        val historyIntegrationIds =
            requireNotNull(history)["content"].values().map { it["snapshot"]["integrationId"].asLong() }
        assertThat(historyIntegrationIds).contains(own.integrationId).doesNotContain(other.integrationId)
    }

    @Test
    fun `gives the same 404 for a configuration without access as for an unknown id and deletes nothing`() {
        val (_, other) = configurations()
        givenUserToken()
        AuthorizationServiceStub.sourceApplicationIds = "[$ACCESSIBLE_SOURCE_APPLICATION_ID]"

        assertThat(get("/api/intern/konfigurasjoner/${other.id}")).isEqualTo(HttpStatus.NOT_FOUND)
        assertThat(get("/api/intern/konfigurasjoner/${Long.MAX_VALUE}")).isEqualTo(HttpStatus.NOT_FOUND)
        assertThat(get("/api/intern/konfigurasjoner/${other.id}/history?page=0&size=20"))
            .isEqualTo(HttpStatus.NOT_FOUND)
        assertThat(get("/api/intern/konfigurasjoner/${Long.MAX_VALUE}/history?page=0&size=20"))
            .isEqualTo(HttpStatus.NOT_FOUND)
        val deleted =
            client()
                .delete()
                .uri("/api/intern/konfigurasjoner/${other.id}")
                .headers { it.setBearerAuth("token") }
                .exchange { _, response -> response.statusCode }
        assertThat(deleted).isEqualTo(HttpStatus.NOT_FOUND)
        assertThat(configurationRepository.existsById(other.id!!)).isTrue()
    }

    @Test
    fun `gives 404 when the configuration's source application cannot be determined`() {
        // The entity requires a source application, but the column allows NULL, as in older data.
        val withoutSourceApplication = integration(OTHER_SOURCE_APPLICATION_ID).also { saved += it }
        JdbcTemplate(integrationDataSource)
            .update("update integration set source_application_id = null where id = ?", withoutSourceApplication.id)
        val orphan = configuration(integrationId = Long.MAX_VALUE)
        val unowned = configuration(integrationId = withoutSourceApplication.id)
        givenUserToken()
        AuthorizationServiceStub.sourceApplicationIds = "[$ACCESSIBLE_SOURCE_APPLICATION_ID]"

        // The integration's mapper requires a source application, so it must be checked before mapping (not 500).
        assertThat(get("/api/intern/integrasjoner/${withoutSourceApplication.id}")).isEqualTo(HttpStatus.NOT_FOUND)
        assertThat(get("/api/intern/konfigurasjoner/${orphan.id}")).isEqualTo(HttpStatus.NOT_FOUND)
        assertThat(get("/api/intern/konfigurasjoner/${unowned.id}")).isEqualTo(HttpStatus.NOT_FOUND)
        assertThat(delete("/api/intern/konfigurasjoner/${unowned.id}")).isEqualTo(HttpStatus.NOT_FOUND)
        assertThat(configurationRepository.existsById(unowned.id!!)).isTrue()
    }

    @Test
    fun `shows the history of a deleted configuration to a user with access (FFS-2431)`() {
        val (own, _) = configurations()
        givenUserToken()
        AuthorizationServiceStub.sourceApplicationIds = "[$ACCESSIBLE_SOURCE_APPLICATION_ID]"

        assertThat(delete("/api/intern/konfigurasjoner/${own.id}")).isEqualTo(HttpStatus.NO_CONTENT)
        assertThat(get("/api/intern/konfigurasjoner/${own.id}/history?page=0&size=20")).isEqualTo(HttpStatus.OK)
    }

    @Test
    fun `pages integrations with 50 per page when only side is given`() {
        val sourceApplicationId = 9004L
        repeat(51) { saved += integration(sourceApplicationId) }
        givenUserToken()
        AuthorizationServiceStub.sourceApplicationIds = "[$sourceApplicationId]"

        val (status, _, body) = call(HttpMethod.GET, "/api/intern/integrasjoner?side=0")

        assertThat(status).isEqualTo(200)
        assertThat(body!!["content"].size()).isEqualTo(50)
        assertThat(body["totalElements"].asLong()).isEqualTo(51L)
    }

    @Test
    fun `gives 400 for page parameters without side instead of the whole list`() {
        givenUserToken()
        AuthorizationServiceStub.sourceApplicationIds = "[$ACCESSIBLE_SOURCE_APPLICATION_ID]"

        listOf("antall=25", "sorteringFelt=state", "sorteringRetning=DESC").forEach { query ->
            assertProblem(
                call(HttpMethod.GET, "/api/intern/integrasjoner?$query"),
                400,
                "Request parameter 'side' is required with '${query.substringBefore('=')}'",
            )
        }
    }

    @Test
    fun `gives 400 for invalid paging and sorting of integrations`() {
        givenUserToken()
        AuthorizationServiceStub.sourceApplicationIds = "[$ACCESSIBLE_SOURCE_APPLICATION_ID]"

        assertProblem(
            call(HttpMethod.GET, "/api/intern/integrasjoner?side=0&sorteringFelt=nope"),
            400,
            "Unknown sort property 'nope'",
        )
        assertProblem(
            call(HttpMethod.GET, "/api/intern/integrasjoner?side=-1"),
            400,
            "Validation error: ['side must be greater than or equal to 0']",
        )
        assertProblem(
            call(HttpMethod.GET, "/api/intern/integrasjoner?side=0&antall=0"),
            400,
            "Validation error: ['antall must be greater than or equal to 1']",
        )
    }

    @Test
    fun `gives 400 with problem details for invalid paging and sorting of configurations`() {
        givenUserToken()
        AuthorizationServiceStub.sourceApplicationIds = "[$ACCESSIBLE_SOURCE_APPLICATION_ID]"
        val base = "/api/intern/konfigurasjoner?sorteringRetning=ASC"

        assertProblem(
            call(HttpMethod.GET, "$base&side=0&antall=5&sorteringFelt=nope"),
            400,
            "Unknown sort property 'nope'",
        )
        assertProblem(
            call(HttpMethod.GET, "$base&side=0&antall=5&sorteringFelt="),
            400,
            "Validation error: ['sorteringFelt must not be blank']",
        )
        assertProblem(
            call(HttpMethod.GET, "$base&side=-1&antall=5&sorteringFelt=id"),
            400,
            "Validation error: ['side must be greater than or equal to 0']",
        )
        assertProblem(
            call(HttpMethod.GET, "$base&side=0&antall=0&sorteringFelt=id"),
            400,
            "Validation error: ['antall must be greater than or equal to 1']",
        )
    }

    @Test
    fun `gives 400 for an invalid request body in every domain`() {
        givenUserToken()
        AuthorizationServiceStub.sourceApplicationIds = "[$ACCESSIBLE_SOURCE_APPLICATION_ID]"

        assertProblem(call(HttpMethod.POST, "/api/intern/integrasjoner", "{bad"), 400, "Malformed request body")
        assertProblem(
            call(HttpMethod.POST, "/api/intern/integrasjoner", "{}"),
            400,
            "Validation errors: ['destination must not be blank', 'sourceApplicationId must not be null', " +
                "'sourceApplicationIntegrationId must not be blank']",
        )
        assertProblem(call(HttpMethod.POST, "/api/intern/value-convertings", "{bad"), 400, "Malformed request body")
        assertProblem(
            call(HttpMethod.POST, "/api/intern/value-convertings", "{}"),
            400,
            "Missing or invalid value for 'displayName'",
        )
        assertProblem(call(HttpMethod.POST, "/api/intern/metadata", "{bad"), 400, "Malformed request body")
        assertThat(call(HttpMethod.POST, "/api/intern/metadata", "{}").first).isEqualTo(400)
        assertProblem(call(HttpMethod.POST, "/api/intern/konfigurasjoner", "{bad"), 400, "Malformed request body")
        assertProblem(
            call(HttpMethod.POST, "/api/intern/konfigurasjoner", "{}"),
            400,
            "Validation error: ['integrationId must not be null']",
        )
    }

    @Test
    fun `gives 403 with detail when a request names a source application without access`() {
        givenUserToken()
        AuthorizationServiceStub.sourceApplicationIds = "[$ACCESSIBLE_SOURCE_APPLICATION_ID]"
        val detail =
            "You do not have permission to access or modify data that is related to source application " +
                "with id=$OTHER_SOURCE_APPLICATION_ID"

        listOf(
            "/api/intern/integrasjoner?sourceApplicationId=$OTHER_SOURCE_APPLICATION_ID",
            "/api/intern/integrasjoner?side=0&sourceApplicationIds=$OTHER_SOURCE_APPLICATION_ID",
            "/api/intern/metadata?kildeapplikasjonIds=$ACCESSIBLE_SOURCE_APPLICATION_ID,$OTHER_SOURCE_APPLICATION_ID",
        ).forEach { assertProblem(call(HttpMethod.GET, it), 403, detail) }
    }

    @Test
    fun `answers routing errors with problem details`() {
        givenUserToken()

        assertProblem(
            call(
                HttpMethod.GET,
                "/api/intern/metadata?kildeapplikasjonId=1&kildeapplikasjonIntegrasjonId=a&bareSisteVersjoner=true",
            ),
            400,
            "Request parameter 'bareSisteVersjoner' cannot be combined with 'kildeapplikasjonIntegrasjonId'",
        )
        assertProblem(call(HttpMethod.GET, "/api/intern/metadata"), 400)
        assertProblem(call(HttpMethod.GET, "/api/intern/finnes-ikke"), 404)
        val methodNotAllowed =
            client()
                .put()
                .uri("/api/intern/integrasjoner/1")
                .headers { it.setBearerAuth("token") }
                .exchange { _, response -> response.statusCode.value() to response.headers.allow }
        assertThat(methodNotAllowed.first).isEqualTo(405)
        assertThat(methodNotAllowed.second).contains(HttpMethod.GET, HttpMethod.PATCH)
        assertProblem(call(HttpMethod.PUT, "/api/intern/integrasjoner/1", "{}"), 405)
    }

    private fun call(
        method: HttpMethod,
        path: String,
        body: String? = null,
        token: String = "token",
    ): Triple<Int, MediaType?, JsonNode?> =
        client()
            .method(method)
            .uri(path)
            .headers {
                it.setBearerAuth(token)
                it.contentType = MediaType.APPLICATION_JSON
            }.let { request -> body?.let { request.body(it) } ?: request }
            .exchange { _, response ->
                val text = response.body.readAllBytes().decodeToString()
                Triple(
                    response.statusCode.value(),
                    response.headers.contentType,
                    text.takeIf { it.isNotBlank() }?.let { JsonMapper.shared().readTree(it) },
                )
            }

    private fun assertProblem(
        response: Triple<Int, MediaType?, JsonNode?>,
        status: Int,
        detail: String? = null,
    ) {
        val (actualStatus, contentType, body) = response
        assertThat(actualStatus).isEqualTo(status)
        assertThat(contentType).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON)
        assertThat(body!!["status"].asInt()).isEqualTo(status)
        detail?.let { assertThat(body["detail"].asString()).isEqualTo(it) }
    }

    private fun configuration(integrationId: Long?): Configuration =
        configurationRepository
            .save(Configuration(integrationId = integrationId, integrationMetadataId = 1L, mapping = ObjectMapping()))
            .also { savedConfigurations += it }

    private fun delete(path: String): HttpStatusCode =
        client()
            .delete()
            .uri(path)
            .headers { it.setBearerAuth("token") }
            .exchange { _, response -> response.statusCode }

    /** One configuration in the accessible source application's integration, one in the other's. */
    private fun configurations(): Pair<Configuration, Configuration> {
        val own =
            configurationRepository.save(
                Configuration(integrationId = saved.first().id, integrationMetadataId = 1L, mapping = ObjectMapping()),
            )
        val other =
            configurationRepository.save(
                Configuration(integrationId = saved.last().id, integrationMetadataId = 1L, mapping = ObjectMapping()),
            )
        savedConfigurations += listOf(own, other)
        return own to other
    }

    @Test
    fun `rejects a request without token`() {
        assertThat(get("/api/intern/integrasjoner", token = null)).isEqualTo(HttpStatus.UNAUTHORIZED)
    }

    private fun integration(
        sourceApplicationId: Long,
        state: Integration.State = Integration.State.DEACTIVATED,
    ): Integration =
        integrationRepository.save(
            Integration(
                sourceApplicationId = sourceApplicationId,
                sourceApplicationIntegrationId = "security-test-${UUID.randomUUID()}",
                destination = "test",
                state = state,
            ),
        )

    private fun givenUserToken(
        objectIdentifier: String = UUID.randomUUID().toString(),
        audience: String = FRONTEND_CLIENT_ID,
        organizationId: String = TENANT_ORG_ID,
    ) {
        whenever(jwtDecoder.decode(any())).thenReturn(
            Jwt
                .withTokenValue("token")
                .header("alg", "none")
                .subject("opaque-user-id")
                .audience(listOf(audience))
                .claim("scope", "end-user-profile fint-api")
                .claim("organizationid", organizationId)
                .claim("objectidentifier", objectIdentifier)
                .claim("roles", listOf(UserRole.USER.claimValue))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build(),
        )
    }

    private fun client() = RestClient.create("http://localhost:$port")

    private fun get(
        path: String,
        token: String? = "token",
    ): HttpStatusCode =
        client()
            .get()
            .uri(path)
            .headers { headers -> token?.let { headers.setBearerAuth(it) } }
            .exchange { _, response -> response.statusCode }

    /** NAM's token endpoint and authorization-service, on one local port. */
    private object AuthorizationServiceStub {
        data class Request(
            val path: String,
            val authorization: String?,
        )

        val requests = CopyOnWriteArrayList<Request>()

        @Volatile
        var sourceApplicationIds = "[]"

        @Volatile
        var status = 200

        val baseUrl: String by lazy {
            val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
            server.createContext("/") { exchange ->
                requests += Request(exchange.requestURI.path, exchange.requestHeaders.getFirst("Authorization"))
                val (code, body) =
                    if (exchange.requestURI.path == "/token") {
                        200 to """{"access_token":"$INTERNAL_TOKEN","token_type":"Bearer","expires_in":300}"""
                    } else {
                        status to sourceApplicationIds
                    }
                val bytes = body.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(code, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            server.start()
            "http://localhost:${server.address.port}"
        }

        fun reset() {
            requests.clear()
            sourceApplicationIds = "[]"
            status = 200
        }
    }

    companion object {
        @DynamicPropertySource
        @JvmStatic
        fun authorizationServiceProperties(registry: DynamicPropertyRegistry) {
            registry.add("novari.flyt.security.authorization.base-url") { AuthorizationServiceStub.baseUrl }
            registry.add("spring.security.oauth2.client.provider.fint-idp.token-uri") {
                "${AuthorizationServiceStub.baseUrl}/token"
            }
        }
    }
}

private const val FRONTEND_CLIENT_ID = "frontend-client"
private const val TENANT_ORG_ID = "fintlabs.no"
private const val INTERNAL_TOKEN = "internal-client-token"
private const val ACCESSIBLE_SOURCE_APPLICATION_ID = 9001L
private const val OTHER_SOURCE_APPLICATION_ID = 9002L
