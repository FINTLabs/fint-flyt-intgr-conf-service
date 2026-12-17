package no.novari.flyt.catalog.integration.api

import no.novari.flyt.catalog.integration.api.dto.IntegrationDto
import no.novari.flyt.catalog.integration.api.dto.IntegrationPatchDto
import no.novari.flyt.catalog.integration.api.dto.IntegrationPostDto
import no.novari.flyt.catalog.integration.application.IntegrationService
import no.novari.flyt.catalog.integration.application.IntegrationUpdateValidationService
import no.novari.flyt.catalog.integration.persistence.entity.Integration
import no.novari.flyt.catalog.integration.web.IntegrationAlreadyExistsException
import no.novari.flyt.catalog.integration.web.NotFoundException
import no.novari.flyt.catalog.security.AuthorizationService
import no.novari.flyt.catalog.security.SourceApplicationForbiddenException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.kotlin.any
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.HttpStatus
import org.springframework.security.core.Authentication
import org.springframework.web.server.ResponseStatusException

@ExtendWith(MockitoExtension::class)
class IntegrationControllerTest {
    @Mock
    private lateinit var integrationService: IntegrationService

    @Mock
    private lateinit var integrationUpdateValidationService: IntegrationUpdateValidationService

    @Mock
    private lateinit var authorizationService: AuthorizationService

    @Mock
    private lateinit var authentication: Authentication

    private lateinit var controller: IntegrationController

    @BeforeEach
    fun setUp() {
        controller =
            IntegrationController(
                integrationService,
                integrationUpdateValidationService,
                authorizationService,
            )
    }

    @Test
    fun `returns integrations for user's authorized source applications`() {
        val candidateSourceApplicationIds = setOf(1L, 2L, 3L)
        val authorizedSourceApplicationIds = setOf(1L, 2L)
        val expectedIntegrations =
            listOf(
                IntegrationDto(
                    id = 1L,
                    sourceApplicationId = 1L,
                    sourceApplicationIntegrationId = "integration-1",
                    destination = "Destination 1",
                    state = Integration.State.ACTIVE,
                ),
                IntegrationDto(
                    id = 2L,
                    sourceApplicationId = 2L,
                    sourceApplicationIntegrationId = "integration-2",
                    destination = "Destination 2",
                    state = Integration.State.DEACTIVATED,
                ),
            )

        whenever(integrationService.findDistinctSourceApplicationIds()).thenReturn(candidateSourceApplicationIds)
        whenever(
            authorizationService.getUserAuthorizedSourceApplicationIds(candidateSourceApplicationIds),
        ).thenReturn(authorizedSourceApplicationIds)
        whenever(integrationService.findAllBySourceApplicationIds(authorizedSourceApplicationIds))
            .thenReturn(expectedIntegrations)

        val response = controller.listIntegrations(null, emptyMap())

        assertEquals(expectedIntegrations.size, response.size)
        assertTrue(response.containsAll(expectedIntegrations))
        verify(integrationService).findDistinctSourceApplicationIds()
        verify(authorizationService).getUserAuthorizedSourceApplicationIds(candidateSourceApplicationIds)
        verify(integrationService).findAllBySourceApplicationIds(authorizedSourceApplicationIds)
        verify(integrationService, never()).findAll()
    }

    @Test
    fun `returns paginated integrations with totals`() {
        val candidateSourceApplicationIds = setOf(1L, 2L, 3L)
        val authorizedSourceApplicationIds = setOf(1L, 2L)
        val integration =
            IntegrationDto(
                id = 1L,
                sourceApplicationId = 1L,
                sourceApplicationIntegrationId = "integration-1",
                destination = "Destination 1",
                state = Integration.State.ACTIVE,
            )
        val page = PageImpl(listOf(integration), PageRequest.of(0, 10), 1)

        whenever(integrationService.findDistinctSourceApplicationIds()).thenReturn(candidateSourceApplicationIds)
        whenever(
            authorizationService.getUserAuthorizedSourceApplicationIds(candidateSourceApplicationIds),
        ).thenReturn(authorizedSourceApplicationIds)
        whenever(integrationService.findAllBySourceApplicationIds(eq(authorizedSourceApplicationIds), any(), eq(null)))
            .thenReturn(page)

        val response =
            controller.listIntegrationsPaginated(
                page = 0,
                size = 10,
                sortProperty = "id",
                sortDirection = Sort.Direction.ASC,
                sourceApplicationId = null,
            )

        assertEquals(listOf(integration), response.content)
        assertEquals(1L, response.totalElements)
        assertEquals(1, response.totalPages)
    }

    @Test
    fun `returns integration when found`() {
        val integration =
            IntegrationDto(
                id = 1L,
                sourceApplicationId = 1L,
                sourceApplicationIntegrationId = "integration-1",
                destination = "destination",
                state = Integration.State.ACTIVE,
            )

        stubFindById(1L, integration)
        whenever(authorizationService.sourceApplicationAccess()).thenReturn { it == 1L }

        val response = controller.getIntegrationById(1L)

        assertEquals(integration, response)
    }

    @Test
    fun `throws not found when the user has no access to the integration`() {
        stubFindById(
            1L,
            IntegrationDto(
                id = 1L,
                sourceApplicationId = 1L,
                sourceApplicationIntegrationId = "integration-1",
                destination = "destination",
                state = Integration.State.ACTIVE,
            ),
        )
        whenever(authorizationService.sourceApplicationAccess()).thenReturn { it != 1L }

        assertThrows<NotFoundException> { controller.getIntegrationById(1L) }
        assertThrows<NotFoundException> { controller.updateIntegration(1L, IntegrationPatchDto(destination = "x")) }

        verify(integrationService, never()).updateById(any(), any())
    }

    @Test
    fun `throws not found when integration is missing`() {
        whenever(authorizationService.sourceApplicationAccess()).thenReturn { true }
        stubFindById(1L, null)

        val exception =
            assertThrows<NotFoundException> {
                controller.getIntegrationById(1L)
            }

        assertTrue(exception.message.contains("404"))
    }

    @Test
    fun `throws forbidden naming the source application when filtering by one without access`() {
        whenever(authorizationService.getUserAuthorizedSourceApplicationIds(setOf(3L)))
            .thenReturn(setOf(1L, 2L))

        val exception =
            assertThrows<SourceApplicationForbiddenException> { controller.listIntegrations(3L, emptyMap()) }
        assertTrue(exception.reason!!.endsWith("source application with id=3"))
    }

    @Test
    fun `creates integration when valid`() {
        val postDto = IntegrationPostDto(1L, "integration-1", "destination")
        val savedIntegration =
            IntegrationDto(
                id = 1L,
                sourceApplicationId = 1L,
                sourceApplicationIntegrationId = "integration-1",
                destination = "destination",
                state = Integration.State.DEACTIVATED,
            )

        whenever(
            integrationService.existsIntegrationBySourceApplicationIdAndSourceApplicationIntegrationId(
                1L,
                "integration-1",
            ),
        ).thenReturn(false)
        whenever(integrationService.save(postDto)).thenReturn(savedIntegration)

        val response = controller.createIntegration(postDto)

        assertEquals(savedIntegration, response)
        verify(authorizationService).checkIfUserHasAccessToSourceApplication(1L)
    }

    @Test
    fun `throws conflict when posting duplicate integration`() {
        val postDto = IntegrationPostDto(1L, "integration-1", "destination")

        whenever(
            integrationService.existsIntegrationBySourceApplicationIdAndSourceApplicationIntegrationId(
                1L,
                "integration-1",
            ),
        ).thenReturn(true)

        val exception =
            assertThrows<IntegrationAlreadyExistsException> {
                controller.createIntegration(postDto)
            }

        assertTrue(exception.message.contains("409"))
        assertEquals("Integration already exists", exception.reason)
    }

    @Test
    fun `checks access before checking for a duplicate integration`() {
        val postDto = IntegrationPostDto(1L, "integration-1", "destination")
        doThrow(ResponseStatusException(HttpStatus.FORBIDDEN))
            .whenever(authorizationService)
            .checkIfUserHasAccessToSourceApplication(1L)

        assertThrows<ResponseStatusException> {
            controller.createIntegration(postDto)
        }

        verify(integrationService, never())
            .existsIntegrationBySourceApplicationIdAndSourceApplicationIntegrationId(any(), any())
    }

    @Test
    fun `delegates patch validation to update validation service`() {
        val existingIntegration =
            IntegrationDto(
                id = 1L,
                sourceApplicationId = 1L,
                sourceApplicationIntegrationId = "integration-1",
                destination = "destination",
                state = Integration.State.DEACTIVATED,
            )
        val patchDto =
            IntegrationPatchDto(
                destination = "updated-destination",
                state = Integration.State.ACTIVE,
                activeConfigurationId = 42L,
            )
        val updatedIntegration =
            existingIntegration.copy(
                destination = "updated-destination",
                state = Integration.State.ACTIVE,
                activeConfigurationId = 42L,
            )

        stubFindById(1L, existingIntegration)
        whenever(authorizationService.sourceApplicationAccess()).thenReturn { it == 1L }
        whenever(integrationService.updateById(1L, patchDto)).thenReturn(updatedIntegration)

        val response = controller.updateIntegration(1L, patchDto)

        assertEquals(updatedIntegration, response)
        verify(integrationUpdateValidationService).validate(1L, updatedIntegration)
    }

    // Applies the access predicate the controller passes, as IntegrationService does before mapping.
    private fun stubFindById(
        integrationId: Long,
        integration: IntegrationDto?,
    ) {
        whenever(integrationService.findById(eq(integrationId), any())).thenAnswer { call ->
            integration?.takeIf { call.getArgument<(Long) -> Boolean>(1)(it.sourceApplicationId) }
        }
    }
}
