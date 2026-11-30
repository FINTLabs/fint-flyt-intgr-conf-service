package no.novari.flyt.catalog

import jakarta.persistence.EntityManagerFactory
import jakarta.validation.Validator
import no.novari.flyt.catalog.database.CatalogSchemas
import no.novari.flyt.catalog.discovery.kafka.IntegrationMetadataEventHandler
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.hibernate.cfg.AvailableSettings
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.getBean
import org.springframework.context.ApplicationContext
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import org.springframework.transaction.PlatformTransactionManager
import javax.sql.DataSource

class ApplicationTest : CatalogIntegrationTest() {
    @Autowired
    lateinit var context: ApplicationContext

    @Autowired
    lateinit var schemas: CatalogSchemas

    @ParameterizedTest
    @CsvSource(
        "ownSchemaDataSource,       own",
        "integrationDataSource,     integration",
        "configurationDataSource,   configuration",
        "valueConvertingDataSource, valueConverting",
        "discoveryDataSource,       discovery",
    )
    fun `each data source connects to its own schema`(
        beanName: String,
        schemaProperty: String,
    ) {
        context.getBean<DataSource>(beanName).connection.use { connection ->
            assertThat(connection.isValid(1)).isTrue()
            assertThat(connection.schema).isEqualTo(schemaOf(schemaProperty))
        }
    }

    @ParameterizedTest
    @CsvSource(
        "integrationFlyway,     integration,     2",
        "configurationFlyway,   configuration,   6",
        "valueConvertingFlyway, valueConverting, 5",
        "discoveryFlyway,       discovery,       2",
    )
    fun `each flyway configuration validates its own schema without checksum mismatches`(
        beanName: String,
        schemaProperty: String,
        expectedMigrations: Int,
    ) {
        val flyway = context.getBean<Flyway>(beanName)

        assertThat(flyway.validateWithResult().validationSuccessful).isTrue()
        assertThat(flyway.info().pending()).isEmpty()
        // Flyway skriver også en versjonsløs rad for skjemaopprettelsen.
        assertThat(flyway.info().applied().mapNotNull { it.version?.version })
            .hasSize(expectedMigrations)
        assertThat(flyway.configuration.schemas).containsExactly(schemaOf(schemaProperty))
        // flyway_schema_history.script er filnavnet, ikke stien. Det er det som gjør at radene de
        // gamle tjenestene skrev fortsatt matcher etter at filene flyttet til hver sin katalog.
        assertThat(flyway.info().applied().mapNotNull { it.script }).noneMatch { it.contains("/") }
    }

    /**
     * Testen over validerer mot historikk de samme filene nettopp skrev, og kan derfor ikke oppdage at
     * en kopiert migrering har kommet i utakt med originalen. I drift møter Flyway historikk de gamle
     * tjenestene skrev, og sammenligner `script` og `checksum` mot den. Begge feltene er derfor pinnet
     * mot verdiene fra de gamle repoene, ikke mot våre egne kopier.
     */
    @ParameterizedTest
    @CsvSource(
        "integrationFlyway,     integration",
        "configurationFlyway,   configuration",
        "valueConvertingFlyway, valueconverting",
        "discoveryFlyway,       discovery",
    )
    fun `the migrations still carry the checksums the old services recorded in production`(
        beanName: String,
        domain: String,
    ) {
        val flyway = context.getBean<Flyway>(beanName)

        val actual =
            flyway
                .info()
                .all()
                .filter { it.version != null }
                .associate { it.script to it.checksum }

        assertThat(actual).containsExactlyInAnyOrderEntriesOf(LEGACY_CHECKSUMS.getValue(domain))
    }

    @Test
    fun `only the two envers-audited persistence units register the revision entity`() {
        assertThat(entityNamesOf("configurationEntityManagerFactory")).contains(REVISION_ENTITY)
        assertThat(entityNamesOf("valueConvertingEntityManagerFactory")).contains(REVISION_ENTITY)
        assertThat(entityNamesOf("integrationEntityManagerFactory")).doesNotContain(REVISION_ENTITY)
        assertThat(entityNamesOf("discoveryEntityManagerFactory")).doesNotContain(REVISION_ENTITY)
    }

    @Test
    fun `the service's own empty schema is the primary persistence unit`() {
        assertThat(context.getBean<DataSource>())
            .isSameAs(context.getBean("ownSchemaDataSource"))
        assertThat(context.getBean<EntityManagerFactory>())
            .isSameAs(context.getBean("ownSchemaEntityManagerFactory"))
        assertThat(context.getBean<PlatformTransactionManager>())
            .isSameAs(context.getBean("ownSchemaTransactionManager"))
    }

    @Test
    fun `the primary persistence unit has no entities, so an unqualified write cannot reach domain data`() {
        assertThat(entityNamesOf("ownSchemaEntityManagerFactory")).isEmpty()
    }

    @Test
    fun `the value converting entity belongs to exactly one persistence unit`() {
        assertThat(entityNamesOf("valueConvertingEntityManagerFactory")).contains(VALUE_CONVERSION_ENTITY)
        listOf(
            "ownSchemaEntityManagerFactory",
            "integrationEntityManagerFactory",
            "configurationEntityManagerFactory",
            "discoveryEntityManagerFactory",
        ).forEach { beanName ->
            assertThat(entityNamesOf(beanName))
                .describedAs(beanName)
                .doesNotContain(VALUE_CONVERSION_ENTITY)
        }
    }

    @Test
    fun `the integration entity belongs to exactly one persistence unit`() {
        assertThat(entityNamesOf("integrationEntityManagerFactory")).contains(INTEGRATION_ENTITY)
        listOf(
            "ownSchemaEntityManagerFactory",
            "configurationEntityManagerFactory",
            "valueConvertingEntityManagerFactory",
            "discoveryEntityManagerFactory",
        ).forEach { beanName ->
            assertThat(entityNamesOf(beanName))
                .describedAs(beanName)
                .doesNotContain(INTEGRATION_ENTITY)
        }
    }

    @ParameterizedTest
    @CsvSource(
        "Configuration",
        "ObjectMapping",
        "ValueMapping",
        "InstanceCollectionReference",
        "ObjectCollectionMapping",
        "ObjectsFromCollectionMapping",
        "ValueCollectionMapping",
        "ValuesFromCollectionMapping",
    )
    fun `the configuration entities belong to exactly one persistence unit`(entityName: String) {
        assertThat(entityNamesOf("configurationEntityManagerFactory")).contains(entityName)
        listOf(
            "ownSchemaEntityManagerFactory",
            "integrationEntityManagerFactory",
            "valueConvertingEntityManagerFactory",
            "discoveryEntityManagerFactory",
        ).forEach { beanName ->
            assertThat(entityNamesOf(beanName))
                .describedAs(beanName)
                .doesNotContain(entityName)
        }
    }

    /**
     * Configuration-service byttet ut Spring Boots validator med sin egen. Her er den avgrenset til
     * configuration-domenet, så MVC og de andre domenene fortsatt validerer slik de gjorde før.
     */
    @Test
    fun `the configuration validator factory is used only by the configuration persistence unit`() {
        val configurationValidatorFactory = context.getBean("configurationHibernateValidatorFactory")

        assertThat(context.getBean<Validator>())
            .isSameAs(context.getBean("defaultValidator"))
        assertThat(validationFactoryOf("configurationEntityManagerFactory"))
            .isSameAs(configurationValidatorFactory)
        listOf(
            "integrationEntityManagerFactory",
            "valueConvertingEntityManagerFactory",
            "discoveryEntityManagerFactory",
        ).forEach { beanName ->
            assertThat(validationFactoryOf(beanName)).describedAs(beanName).isNotSameAs(configurationValidatorFactory)
        }
    }

    @Test
    fun `only the integration persistence unit skips bean validation on save`() {
        assertThat(validationModeOf("integrationEntityManagerFactory")).hasToString("NONE")
        listOf(
            "configurationEntityManagerFactory",
            "valueConvertingEntityManagerFactory",
            "discoveryEntityManagerFactory",
        ).forEach { beanName ->
            assertThat(validationModeOf(beanName)).describedAs(beanName).hasToString("AUTO")
        }
    }

    @ParameterizedTest
    @CsvSource(
        "IntegrationMetadata",
        "InstanceMetadataContent",
        "InstanceMetadataCategory",
        "InstanceObjectCollectionMetadata",
        "InstanceValueMetadata",
    )
    fun `the discovery entities belong to exactly one persistence unit`(entityName: String) {
        assertThat(entityNamesOf("discoveryEntityManagerFactory")).contains(entityName)
        listOf(
            "ownSchemaEntityManagerFactory",
            "integrationEntityManagerFactory",
            "configurationEntityManagerFactory",
            "valueConvertingEntityManagerFactory",
        ).forEach { beanName ->
            assertThat(entityNamesOf(beanName))
                .describedAs(beanName)
                .doesNotContain(entityName)
        }
    }

    /**
     * Klientene — acos-gateway og gateways bygget på flyt-gateway-starter — skal ikke bygges eller
     * deployes på nytt. Topic-navnet er derfor kontrakt, og det bygges av tjenestens egen
     * konfigurasjon, ikke av noe klienten sender.
     */
    @Test
    fun `the metadata consumer listens on the topic its clients produce to`() {
        val container =
            context
                .getBean<KafkaListenerEndpointRegistry>()
                .getListenerContainer(IntegrationMetadataEventHandler.LISTENER_ID)

        assertThat(container?.groupId).isEqualTo("fint-flyt-intgr-conf-service")
        assertThat(container?.containerProperties?.topics)
            .containsExactly("test-no.flyt.event.integration-metadata-received")
    }

    /**
     * Request/reply er erstattet av det interne klient-API-et (FFS-2392) og fjernet (FFS-2400). De fire
     * første topicene brukte domenene til å slå opp i hverandre før de ble samlet i denne tjenesten.
     */
    @ParameterizedTest
    @CsvSource(
        "test-no.flyt.request.integration.by.integration-id",
        "test-no.flyt.request.configuration.by.configuration-id",
        "test-no.flyt.request.metadata.by.metadata-id",
        "test-no.flyt.request.instance-metadata.by.metadata-id",
        "test-no.flyt.request.value-converting.by.value-converting-id",
        // integration.by.source-application-id-and-source-application-integration-id is still answered by the
        // legacy package for altinn-gateway, digisak-gateway and vigo-gateway. Add it back with FFS-2400.
        "test-no.flyt.request.active-configuration-id.by.integration-id",
        "test-no.flyt.request.mapping.by.configuration-id",
    )
    fun `no consumer listens on a request topic`(topic: String) {
        val listenedTopics =
            context
                .getBean<KafkaListenerEndpointRegistry>()
                .allListenerContainers
                .also { assertThat(it).isNotEmpty() }
                .flatMap {
                    it.containerProperties.topics
                        .orEmpty()
                        .toList()
                }

        assertThat(listenedTopics).doesNotContain(topic)
    }

    @Test
    fun `each envers-audited schema has its own revinfo sequence`() {
        listOf(schemas.configuration, schemas.valueConverting).forEach { schema ->
            context.getBean<DataSource>("configurationDataSource").connection.use { connection ->
                connection
                    .prepareStatement(
                        "SELECT count(*) FROM information_schema.sequences WHERE sequence_schema = ? AND sequence_name = 'revinfo_seq'",
                    ).use { statement ->
                        statement.setString(1, schema)
                        statement.executeQuery().use { rows ->
                            rows.next()
                            assertThat(rows.getInt(1)).describedAs("revinfo_seq i %s", schema).isEqualTo(1)
                        }
                    }
            }
        }
    }

    private fun schemaOf(property: String): String =
        when (property) {
            "own" -> schemas.own
            "integration" -> schemas.integration
            "configuration" -> schemas.configuration
            "valueConverting" -> schemas.valueConverting
            "discovery" -> schemas.discovery
            else -> error("Ukjent skjema: $property")
        }

    private fun validationFactoryOf(beanName: String): Any? =
        context
            .getBean<EntityManagerFactory>(beanName)
            .properties[AvailableSettings.JAKARTA_VALIDATION_FACTORY]

    private fun validationModeOf(beanName: String): Any? =
        context
            .getBean<EntityManagerFactory>(beanName)
            .properties[AvailableSettings.JAKARTA_VALIDATION_MODE]

    private fun entityNamesOf(beanName: String): List<String> =
        context
            .getBean<EntityManagerFactory>(beanName)
            .metamodel.entities
            .map { it.name }

    companion object {
        private const val REVISION_ENTITY = "ActorRevisionEntity"
        private const val VALUE_CONVERSION_ENTITY = "ValueConversion"
        private const val INTEGRATION_ENTITY = "Integration"

        private val LEGACY_CHECKSUMS: Map<String, Map<String, Int>> =
            ApplicationTest::class.java
                .getResourceAsStream("/legacy-flyway-checksums.txt")!!
                .bufferedReader()
                .readLines()
                .filterNot { it.isBlank() || it.startsWith("#") }
                .map { it.split("|") }
                .groupBy({ it[0] }, { it[1] to it[2].toInt() })
                .mapValues { (_, entries) -> entries.toMap() }
    }
}
