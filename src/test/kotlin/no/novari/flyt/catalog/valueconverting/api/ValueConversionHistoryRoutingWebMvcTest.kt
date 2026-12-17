package no.novari.flyt.catalog.valueconverting.api

import no.novari.flyt.audit.history.EntityHistoryEntryDto
import no.novari.flyt.audit.history.HistoryEntryDto
import no.novari.flyt.catalog.security.AuthorizationService
import no.novari.flyt.catalog.validation.ValidationErrorsFormattingService
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionResponse
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionSnapshot
import no.novari.flyt.catalog.valueconverting.application.ValueConversionService
import no.novari.flyt.catalog.valueconverting.domain.ValueConversion
import no.novari.flyt.catalog.valueconverting.domain.ValueConversionHistoryService
import no.novari.flyt.catalog.valueconverting.infrastructure.persistence.ValueConversionRepository
import no.novari.flyt.catalog.web.GlobalExceptionHandler
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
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
import org.springframework.data.web.PageableHandlerMethodArgumentResolver
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.security.core.Authentication
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.json.JsonMapper
import java.util.Optional

@ExtendWith(MockitoExtension::class)
class ValueConversionHistoryRoutingWebMvcTest {
    @Mock
    private lateinit var valueConversionService: ValueConversionService

    @Mock
    private lateinit var valueConversionRepository: ValueConversionRepository

    @Mock
    private lateinit var authorizationService: AuthorizationService

    @Mock
    private lateinit var valueConversionHistoryService: ValueConversionHistoryService

    @Mock
    private lateinit var authentication: Authentication

    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        val valueConversionController = ValueConversionController(valueConversionService, authorizationService)
        val historyController =
            ValueConversionHistoryController(
                valueConversionRepository,
                authorizationService,
                valueConversionHistoryService,
            )
        mockMvc =
            MockMvcBuilders
                .standaloneSetup(valueConversionController, historyController)
                .setControllerAdvice(GlobalExceptionHandler(ValidationErrorsFormattingService()))
                .setCustomArgumentResolvers(PageableHandlerMethodArgumentResolver())
                .setMessageConverters(JacksonJsonHttpMessageConverter(JsonMapper.builder().findAndAddModules()))
                .build()
    }

    @Test
    fun `GET history routes to allHistory and not to getValueConversion`() {
        whenever(authorizationService.getUserAuthorizedSourceApplicationIds(any())).thenReturn(setOf(1L))
        whenever(valueConversionHistoryService.findAllHistory(any(), any(), any()))
            .thenReturn(PageImpl(emptyList<EntityHistoryEntryDto<ValueConversionSnapshot, Long>>()))

        mockMvc
            .perform(get("/api/intern/value-convertings/history").principal(authentication))
            .andExpect(status().isOk)

        verify(valueConversionHistoryService).findAllHistory(any(), any(), any())
        verify(valueConversionService, never()).findById(any(), any())
    }

    @Test
    fun `GET id history routes to history for numeric id`() {
        whenever(valueConversionRepository.findById(5L))
            .thenReturn(Optional.of(ValueConversion(id = 5L, fromApplicationId = 1L)))
        whenever(authorizationService.sourceApplicationAccess()).thenReturn { it == 1L }
        whenever(valueConversionHistoryService.findHistory(eq(5L), any(), any()))
            .thenReturn(PageImpl(emptyList<HistoryEntryDto<ValueConversionSnapshot>>()))

        mockMvc
            .perform(get("/api/intern/value-convertings/5/history").principal(authentication))
            .andExpect(status().isOk)

        verify(valueConversionHistoryService).findHistory(eq(5L), any(), any())
    }

    @Test
    fun `GET numeric id routes to getValueConversion and not to history`() {
        whenever(valueConversionService.findById(eq(5L), any())).thenReturn(
            ValueConversionResponse(
                id = 5L,
                displayName = "name",
                fromApplicationId = 1L,
                fromTypeId = "fromType",
                toApplicationId = "toApp",
                toTypeId = "toType",
            ),
        )
        whenever(authorizationService.sourceApplicationAccess()).thenReturn { it == 1L }

        mockMvc
            .perform(get("/api/intern/value-convertings/5").principal(authentication))
            .andExpect(status().isOk)

        verify(valueConversionService).findById(eq(5L), any())
        verify(valueConversionHistoryService, never()).findHistory(any(), any(), any())
    }

    @Test
    fun `GET id history without source application access should return not found problem detail`() {
        whenever(valueConversionRepository.findById(5L))
            .thenReturn(Optional.of(ValueConversion(id = 5L, fromApplicationId = 3L)))
        whenever(authorizationService.sourceApplicationAccess()).thenReturn { it != 3L }

        mockMvc
            .perform(get("/api/intern/value-convertings/5/history").principal(authentication))
            .andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.title").value("Not Found"))
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.detail").value("Value conversion with id=5 was not found"))

        verify(valueConversionHistoryService, never()).findHistory(any(), any(), any())
    }
}
