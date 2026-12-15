package no.novari.flyt.catalog.valueconverting.api

import no.novari.flyt.catalog.security.AuthorizationService
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionFilterParams
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionRequest
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionResponse
import no.novari.flyt.catalog.valueconverting.api.exception.ValueConversionNotFoundException
import no.novari.flyt.catalog.valueconverting.application.ValueConversionFilter
import no.novari.flyt.catalog.valueconverting.application.ValueConversionService
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.kotlin.any
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.HttpStatus
import org.springframework.security.core.Authentication
import org.springframework.web.server.ResponseStatusException
import java.time.Instant
import java.util.UUID

@ExtendWith(MockitoExtension::class)
class ValueConversionControllerTest {
    @Mock
    private lateinit var valueConversionService: ValueConversionService

    @Mock
    private lateinit var authorizationService: AuthorizationService

    @Mock
    private lateinit var authentication: Authentication

    private lateinit var pageRequest: PageRequest

    @BeforeEach
    fun setUp() {
        pageRequest =
            PageRequest.of(
                0,
                10,
                Sort.by(
                    Sort.Order.asc("displayName"),
                    Sort.Order.asc("id"),
                ),
            )
    }

    private fun getController(): ValueConversionController {
        return ValueConversionController(
            valueConversionService,
            authorizationService,
        )
    }

    private fun validRequest(fromApplicationId: Long = 1L): ValueConversionRequest {
        return ValueConversionRequest(
            displayName = "Display name",
            fromApplicationId = fromApplicationId,
            fromTypeId = "fromType",
            toApplicationId = "toAppId",
            toTypeId = "toType",
            convertingMap = mapOf("A" to "B"),
        )
    }

    private fun validResponse(
        id: Long? = 1L,
        fromApplicationId: Long = 1L,
    ): ValueConversionResponse {
        return ValueConversionResponse(
            id = id,
            displayName = "Display name",
            fromApplicationId = fromApplicationId,
            fromTypeId = "fromType",
            toApplicationId = "toAppId",
            toTypeId = "toType",
            convertingMap = mapOf("A" to "B"),
        )
    }

    private fun validFilterParams(): ValueConversionFilterParams =
        ValueConversionFilterParams().apply {
            page = 0
            size = 10
            sortProperty = "displayName"
            sortDirection = Sort.Direction.ASC
        }

    @Test
    @DisplayName("returns value conversions filtered by source application IDs")
    fun `getting value conversions should filter by source application ids`() {
        val candidateSourceApplicationIds = setOf(1L, 2L, 3L)
        val mockSourceApplicationIds = setOf(1L, 2L)
        whenever(valueConversionService.findDistinctSourceApplicationIds()).thenReturn(candidateSourceApplicationIds)
        whenever(
            authorizationService.getUserAuthorizedSourceApplicationIds(candidateSourceApplicationIds),
        ).thenReturn(mockSourceApplicationIds)

        val mockContent = listOf(mock<ValueConversionResponse>())
        val mockPage = PageImpl(mockContent, pageRequest, mockContent.size.toLong())
        whenever(
            valueConversionService.findAllBySourceApplicationIds(
                pageRequest,
                false,
                mockSourceApplicationIds,
                ValueConversionFilter(),
            ),
        ).thenReturn(mockPage)

        val response =
            getController()
                .getValueConversions(
                    filterParams =
                        validFilterParams().apply {
                            excludeConvertingMap = true
                        },
                )

        verify(valueConversionService).findDistinctSourceApplicationIds()
        verify(authorizationService).getUserAuthorizedSourceApplicationIds(candidateSourceApplicationIds)
        verify(valueConversionService).findAllBySourceApplicationIds(
            pageable = pageRequest,
            includeConversionMap = false,
            authorizedSourceApplicationIds = mockSourceApplicationIds,
            filter = ValueConversionFilter(),
        )

        assertThat(response.content).isEqualTo(mockContent)
    }

    @Test
    @DisplayName("passes optional filter parameters to service")
    fun `getting value conversions should pass optional filter parameters to service`() {
        val candidateSourceApplicationIds = setOf(1L, 2L, 3L)
        val authorizedSourceApplicationIds = setOf(1L, 2L)
        val createdAtFrom = Instant.parse("2026-01-01T00:00:00Z")
        val createdAtTo = Instant.parse("2026-01-31T23:59:59Z")
        val modifiedAtFrom = Instant.parse("2026-02-01T00:00:00Z")
        val modifiedAtTo = Instant.parse("2026-02-28T23:59:59Z")
        val createdBy = UUID.fromString("11111111-1111-1111-1111-111111111111")
        val modifiedBy = UUID.fromString("22222222-2222-2222-2222-222222222222")
        val expectedFilter =
            ValueConversionFilter(
                sourceApplicationIds = setOf(2L, 99L),
                fromTypeId = "text",
                toApplicationId = "archive",
                toTypeId = "code",
                displayName = "county",
                createdBy = createdBy,
                createdAtFrom = createdAtFrom,
                createdAtTo = createdAtTo,
                modifiedBy = modifiedBy,
                modifiedAtFrom = modifiedAtFrom,
                modifiedAtTo = modifiedAtTo,
            )
        val expectedPageRequest =
            PageRequest.of(
                1,
                5,
                Sort.by(
                    Sort.Order.desc("lastModifiedAt"),
                    Sort.Order.desc("id"),
                ),
            )

        whenever(valueConversionService.findDistinctSourceApplicationIds()).thenReturn(candidateSourceApplicationIds)
        whenever(
            authorizationService.getUserAuthorizedSourceApplicationIds(candidateSourceApplicationIds),
        ).thenReturn(authorizedSourceApplicationIds)

        val mockContent = listOf(mock<ValueConversionResponse>())
        val mockPage = PageImpl(mockContent, expectedPageRequest, mockContent.size.toLong())
        whenever(
            valueConversionService.findAllBySourceApplicationIds(
                expectedPageRequest,
                true,
                authorizedSourceApplicationIds,
                expectedFilter,
            ),
        ).thenReturn(mockPage)

        val response =
            getController()
                .getValueConversions(
                    filterParams =
                        validFilterParams().apply {
                            page = 1
                            size = 5
                            sortProperty = "modifiedAt"
                            sortDirection = Sort.Direction.DESC
                            sourceApplicationIds = setOf(2L, 99L)
                            fromTypeId = " text "
                            toApplicationId = "archive"
                            toTypeId = "code"
                            displayName = " county "
                            this.createdBy = createdBy
                            this.createdAtFrom = createdAtFrom
                            this.createdAtTo = createdAtTo
                            this.modifiedBy = modifiedBy
                            this.modifiedAtFrom = modifiedAtFrom
                            this.modifiedAtTo = modifiedAtTo
                        },
                )

        verify(valueConversionService).findAllBySourceApplicationIds(
            pageable = expectedPageRequest,
            includeConversionMap = true,
            authorizedSourceApplicationIds = authorizedSourceApplicationIds,
            filter = expectedFilter,
        )

        assertThat(response.content).isEqualTo(mockContent)
    }

    @Test
    @DisplayName("returns value conversion if found")
    fun `getting value conversion by id should return conversion when found`() {
        val dto = validResponse(id = 1L)
        whenever(valueConversionService.findById(1L)).thenReturn(dto)
        whenever(authorizationService.hasAccessToSourceApplication(dto.fromApplicationId)).thenReturn(true)

        val response = getController().getValueConversion(1L)

        verify(valueConversionService).findById(1L)

        assertThat(response).isEqualTo(dto)
    }

    @Test
    @DisplayName("throws not found if user does not have access to value conversion")
    fun `getting value conversion by id should throw not found when user has no access`() {
        whenever(valueConversionService.findById(1L))
            .thenReturn(validResponse(fromApplicationId = 1L))

        assertThatThrownBy { getController().getValueConversion(1L) }
            .isInstanceOf(ValueConversionNotFoundException::class.java)

        verify(authorizationService).hasAccessToSourceApplication(1L)
    }

    @Test
    @DisplayName("throws not found when value conversion is missing")
    fun `getting value conversion by id should throw not found when conversion is missing`() {
        whenever(valueConversionService.findById(1L)).thenReturn(null)

        assertThatThrownBy { getController().getValueConversion(1L) }
            .isInstanceOf(ValueConversionNotFoundException::class.java)

        verify(valueConversionService).findById(1L)
    }

    @Test
    @DisplayName("deletes value conversion if found and user has access")
    fun `deleting value conversion should delete conversion when found and user has access`() {
        whenever(valueConversionService.findById(1L)).thenReturn(validResponse(id = 1L, fromApplicationId = 2L))
        whenever(authorizationService.hasAccessToSourceApplication(2L)).thenReturn(true)

        getController().deleteValueConversion(1L)

        verify(valueConversionService).findById(1L)
        verify(valueConversionService).delete(1L)
    }

    @Test
    @DisplayName("throws not found when deleting missing value conversion")
    fun `deleting value conversion should throw not found when conversion is missing`() {
        whenever(valueConversionService.findById(1L)).thenReturn(null)

        assertThatThrownBy { getController().deleteValueConversion(1L) }
            .isInstanceOf(ValueConversionNotFoundException::class.java)

        verify(valueConversionService).findById(1L)
        verify(authorizationService, never()).hasAccessToSourceApplication(any())
        verify(valueConversionService, never()).delete(any())
    }

    @Test
    @DisplayName("throws not found when deleting value conversion without access")
    fun `deleting value conversion should throw not found when user has no access`() {
        whenever(valueConversionService.findById(1L))
            .thenReturn(validResponse(fromApplicationId = 1L))

        assertThatThrownBy { getController().deleteValueConversion(1L) }
            .isInstanceOf(ValueConversionNotFoundException::class.java)

        verify(authorizationService).hasAccessToSourceApplication(1L)
        verify(valueConversionService, never()).delete(any())
    }

    @Test
    @DisplayName("throws forbidden if user does not have access to value conversion on POST")
    fun `posting value conversion should throw forbidden when user has no access`() {
        doThrow(ResponseStatusException(HttpStatus.FORBIDDEN, "Forbidden"))
            .whenever(authorizationService)
            .checkIfUserHasAccessToSourceApplication(any())

        val request = validRequest(fromApplicationId = 1L)

        assertThatThrownBy { getController().postValueConversion(request) }
            .isInstanceOf(ResponseStatusException::class.java)
            .hasFieldOrPropertyWithValue("statusCode", HttpStatus.FORBIDDEN)
            .hasMessageContaining("Forbidden")

        verify(authorizationService).checkIfUserHasAccessToSourceApplication(any())
    }

    @Test
    @DisplayName("posts value conversion with no validation errors")
    fun `posting value conversion should return saved conversion when request is valid`() {
        val request = validRequest()
        val responseBody = validResponse()
        whenever(valueConversionService.save(request)).thenReturn(responseBody)

        val response = getController().postValueConversion(request)

        verify(valueConversionService).save(request)

        assertThat(response).isEqualTo(responseBody)
    }

    @Test
    @DisplayName("updates value conversion if found and user has access to both source applications")
    fun `putting value conversion should update conversion when found and user has access`() {
        val request = validRequest(fromApplicationId = 99L)
        val existingResponse = validResponse(id = 1L, fromApplicationId = 2L)
        val updatedResponse = validResponse(id = 1L, fromApplicationId = 99L)
        whenever(valueConversionService.findById(1L)).thenReturn(existingResponse)
        whenever(authorizationService.hasAccessToSourceApplication(2L)).thenReturn(true)
        whenever(valueConversionService.update(1L, request)).thenReturn(updatedResponse)

        val response = getController().putValueConversion(1L, request)

        verify(valueConversionService).findById(1L)
        verify(authorizationService).checkIfUserHasAccessToSourceApplication(99L)
        verify(valueConversionService).update(1L, request)
        assertThat(response).isEqualTo(updatedResponse)
    }

    @Test
    @DisplayName("throws not found when updating missing value conversion")
    fun `putting value conversion should throw not found when conversion is missing`() {
        val request = validRequest()
        whenever(valueConversionService.findById(1L)).thenReturn(null)

        assertThatThrownBy { getController().putValueConversion(1L, request) }
            .isInstanceOf(ValueConversionNotFoundException::class.java)

        verify(valueConversionService).findById(1L)
        verify(authorizationService, never()).hasAccessToSourceApplication(any())
        verify(authorizationService, never()).checkIfUserHasAccessToSourceApplication(any())
        verify(valueConversionService, never()).update(any(), any())
    }

    @Test
    @DisplayName("throws not found when updating value conversion without access")
    fun `putting value conversion should throw not found when user has no access`() {
        val request = validRequest()
        whenever(valueConversionService.findById(1L))
            .thenReturn(validResponse(fromApplicationId = 1L))

        assertThatThrownBy { getController().putValueConversion(1L, request) }
            .isInstanceOf(ValueConversionNotFoundException::class.java)

        verify(authorizationService).hasAccessToSourceApplication(1L)
        verify(valueConversionService, never()).update(any(), any())
    }

    @Test
    @DisplayName("throws forbidden when moving value conversion to a source application without access")
    fun `putting value conversion should throw forbidden without access to the requested source application`() {
        val request = validRequest(fromApplicationId = 99L)
        whenever(valueConversionService.findById(1L))
            .thenReturn(validResponse(fromApplicationId = 1L))
        whenever(authorizationService.hasAccessToSourceApplication(1L)).thenReturn(true)
        doThrow(ResponseStatusException(HttpStatus.FORBIDDEN, "Forbidden"))
            .whenever(authorizationService)
            .checkIfUserHasAccessToSourceApplication(99L)

        assertThatThrownBy { getController().putValueConversion(1L, request) }
            .isInstanceOf(ResponseStatusException::class.java)
            .hasFieldOrPropertyWithValue("statusCode", HttpStatus.FORBIDDEN)

        verify(valueConversionService, never()).update(any(), any())
    }
}
