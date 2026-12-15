package no.novari.flyt.catalog.valueconverting.api

import no.novari.flyt.audit.history.AuditPropertyFilter
import no.novari.flyt.catalog.security.AuthorizationService
import no.novari.flyt.catalog.valueconverting.api.exception.ValueConversionNotFoundException
import no.novari.flyt.catalog.valueconverting.domain.ValueConversion
import no.novari.flyt.catalog.valueconverting.domain.ValueConversionHistoryService
import no.novari.flyt.catalog.valueconverting.infrastructure.persistence.ValueConversionRepository
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.springframework.http.HttpStatus
import org.springframework.security.core.Authentication
import org.springframework.web.server.ResponseStatusException
import java.util.Optional

@ExtendWith(MockitoExtension::class)
class ValueConversionHistoryControllerTest {
    @Mock
    private lateinit var valueConversionRepository: ValueConversionRepository

    @Mock
    private lateinit var authorizationService: AuthorizationService

    @Mock
    private lateinit var valueConversionHistoryService: ValueConversionHistoryService

    @Mock
    private lateinit var authentication: Authentication

    private fun getController(): ValueConversionHistoryController {
        return ValueConversionHistoryController(
            valueConversionRepository,
            authorizationService,
            valueConversionHistoryService,
        )
    }

    @Test
    fun `checkAccess should pass when the user has access to the value conversion`() {
        val valueConversion = ValueConversion(id = 1L, fromApplicationId = 42L)
        whenever(valueConversionRepository.findById(1L)).thenReturn(Optional.of(valueConversion))
        whenever(authorizationService.sourceApplicationAccess()).thenReturn { it == 42L }

        getController().checkAccess(authentication, 1L)
    }

    @Test
    fun `checkAccess should throw not found when value conversion is missing`() {
        whenever(authorizationService.sourceApplicationAccess()).thenReturn { true }
        whenever(valueConversionRepository.findById(1L)).thenReturn(Optional.empty())

        assertThatThrownBy { getController().checkAccess(authentication, 1L) }
            .isInstanceOf(ValueConversionNotFoundException::class.java)
    }

    @Test
    fun `checkAccess should fetch the user's access before the lookup, so an outage gives 503 for an unknown id too`() {
        whenever(authorizationService.sourceApplicationAccess())
            .thenThrow(ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE))

        assertThatThrownBy { getController().checkAccess(authentication, 1L) }
            .isInstanceOf(ResponseStatusException::class.java)
            .hasFieldOrPropertyWithValue("statusCode", HttpStatus.SERVICE_UNAVAILABLE)
        verifyNoInteractions(valueConversionRepository)
    }

    @Test
    fun `checkAccess should throw the same not found when the user has no access`() {
        val valueConversion = ValueConversion(id = 1L, fromApplicationId = 42L)
        whenever(valueConversionRepository.findById(1L)).thenReturn(Optional.of(valueConversion))
        whenever(authorizationService.sourceApplicationAccess()).thenReturn { it != 42L }

        assertThatThrownBy { getController().checkAccess(authentication, 1L) }
            .isInstanceOf(ValueConversionNotFoundException::class.java)
    }

    @Test
    fun `additionalFilter should scope by users authorized source application ids`() {
        val sourceApplicationIds = setOf(1L, 2L)
        val existingSourceApplicationIds = setOf(1L, 2L, 3L)
        whenever(valueConversionRepository.findDistinctSourceApplicationIds())
            .thenReturn(existingSourceApplicationIds)
        whenever(
            authorizationService.getUserAuthorizedSourceApplicationIds(existingSourceApplicationIds),
        ).thenReturn(sourceApplicationIds)

        val filter = getController().additionalFilter(authentication)

        assertThat(filter).isEqualTo(AuditPropertyFilter("fromApplicationId", sourceApplicationIds))
    }
}
