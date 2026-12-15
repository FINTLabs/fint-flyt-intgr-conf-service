package no.novari.flyt.catalog.valueconverting.application

import no.novari.flyt.audit.actor.ActorDisplayResolver
import no.novari.flyt.catalog.security.SourceApplicationForbiddenException
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionRequest
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionResponse
import no.novari.flyt.catalog.valueconverting.api.exception.ValueConversionNotFoundException
import no.novari.flyt.catalog.valueconverting.domain.ValueConversion
import no.novari.flyt.catalog.valueconverting.domain.ValueConversionMapper
import no.novari.flyt.catalog.valueconverting.infrastructure.persistence.ValueConversionRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.InjectMocks
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.jpa.domain.Specification
import java.util.Optional

@ExtendWith(MockitoExtension::class)
class ValueConversionServiceTest {
    @Mock
    private lateinit var valueConversionMapper: ValueConversionMapper

    @Mock
    private lateinit var valueConversionRepository: ValueConversionRepository

    @Mock
    private lateinit var actorDisplayResolver: ActorDisplayResolver

    @InjectMocks
    private lateinit var service: ValueConversionService

    @Test
    fun `finding all by source application ids should return mapped page`() {
        val pageable = PageRequest.of(0, 10)
        val includeConversionMap = false
        val sourceApplicationIds = setOf(1L, 2L)
        val filter = ValueConversionFilter()

        val valueConversion =
            ValueConversion(
                id = 1L,
                displayName = "displayName",
                fromApplicationId = 2L,
                fromTypeId = "fromTypeId",
                toApplicationId = "toApplicationId",
                toTypeId = "toTypeId",
                convertingMap = hashMapOf(),
            )
        val valueConversionPage = PageImpl(listOf(valueConversion), pageable, 1)

        val response =
            ValueConversionResponse(
                id = 1L,
                displayName = "displayName",
                fromApplicationId = 2L,
                fromTypeId = "fromTypeId",
                toApplicationId = "toApplicationId",
                toTypeId = "toTypeId",
                convertingMap = null,
            )

        whenever(valueConversionRepository.findAll(any<Specification<ValueConversion>>(), eq(pageable)))
            .thenReturn(valueConversionPage)
        whenever(actorDisplayResolver.resolveAll(any())).thenReturn(emptyMap())
        whenever(
            valueConversionMapper.toResponse(eq(valueConversion), eq(includeConversionMap), anyOrNull(), anyOrNull()),
        ).thenReturn(response)

        val actualPage =
            service.findAllBySourceApplicationIds(
                pageable,
                includeConversionMap,
                sourceApplicationIds,
                filter,
            )

        assertEquals(1, actualPage.totalElements)
        assertEquals(response, actualPage.content[0])
    }

    @Test
    fun `finding by existing id should return response`() {
        val expectedResponse = mock<ValueConversionResponse>()
        whenever(valueConversionRepository.findById(1L)).thenReturn(Optional.of(stored()))
        whenever(actorDisplayResolver.resolve(anyOrNull())).thenReturn(null)
        whenever(valueConversionMapper.toResponse(any(), any(), anyOrNull(), anyOrNull())).thenReturn(expectedResponse)

        val result = service.findById(1L, ACCESS_TO_2)

        verify(valueConversionMapper).toResponse(any(), eq(true), anyOrNull(), anyOrNull())
        assertEquals(expectedResponse, result)
    }

    @Test
    fun `finding by non existing id should return null`() {
        whenever(valueConversionRepository.findById(1L)).thenReturn(Optional.empty())

        assertNull(service.findById(1L, ACCESS_TO_2))
    }

    @Test
    fun `finding without access or without source application should return null before mapping`() {
        whenever(valueConversionRepository.findById(1L)).thenReturn(Optional.of(stored()))
        whenever(valueConversionRepository.findById(2L)).thenReturn(Optional.of(stored(fromApplicationId = null)))

        assertNull(service.findById(1L) { false })
        assertNull(service.findById(2L) { true })
        verify(valueConversionMapper, never()).toResponse(any(), any(), anyOrNull(), anyOrNull())
    }

    @Test
    fun `saving value conversion should return saved response`() {
        val request = mock<ValueConversionRequest>()
        val entity = mock<ValueConversion>()
        val savedValueConversion = mock<ValueConversion>()
        val expectedResponse = mock<ValueConversionResponse>()

        whenever(valueConversionMapper.toEntity(request)).thenReturn(entity)
        whenever(valueConversionRepository.save(any<ValueConversion>())).thenReturn(savedValueConversion)
        whenever(actorDisplayResolver.resolve(anyOrNull())).thenReturn(null)
        whenever(valueConversionMapper.toResponse(any(), any(), anyOrNull(), anyOrNull())).thenReturn(expectedResponse)

        val result = service.save(request)

        verify(valueConversionMapper).toEntity(request)
        verify(valueConversionRepository).save(any<ValueConversion>())
        verify(valueConversionMapper).toResponse(any(), eq(true), anyOrNull(), anyOrNull())
        assertEquals(expectedResponse, result)
    }

    @Test
    fun `updating existing value conversion should update the locked row and return saved response`() {
        val request = request(fromApplicationId = 2L)
        val existingValueConversion = stored()
        val savedValueConversion = mock<ValueConversion>()
        val expectedResponse = mock<ValueConversionResponse>()

        whenever(valueConversionRepository.findForUpdateById(1L)).thenReturn(existingValueConversion)
        whenever(valueConversionRepository.save(existingValueConversion)).thenReturn(savedValueConversion)
        whenever(actorDisplayResolver.resolve(anyOrNull())).thenReturn(null)
        whenever(valueConversionMapper.toResponse(any(), any(), anyOrNull(), anyOrNull())).thenReturn(expectedResponse)

        val result = service.update(1L, request, ACCESS_TO_2)

        verify(valueConversionMapper).updateEntity(existingValueConversion, request)
        verify(valueConversionRepository).save(existingValueConversion)
        assertEquals(expectedResponse, result)
    }

    @Test
    fun `updating a non existing or inaccessible value conversion should throw not found and change nothing`() {
        whenever(valueConversionRepository.findForUpdateById(1L)).thenReturn(null)
        whenever(valueConversionRepository.findForUpdateById(2L)).thenReturn(stored(id = 2L))
        whenever(valueConversionRepository.findForUpdateById(3L)).thenReturn(stored(id = 3L, fromApplicationId = null))
        // Also without access to the requested source application: not found comes first.
        val request = request(fromApplicationId = 3L)

        assertThrows<ValueConversionNotFoundException> { service.update(1L, request, ACCESS_TO_2) }
        assertThrows<ValueConversionNotFoundException> { service.update(2L, request) { false } }
        assertThrows<ValueConversionNotFoundException> { service.update(3L, request) { true } }

        verify(valueConversionMapper, never()).updateEntity(any(), any())
        verify(valueConversionRepository, never()).save(any<ValueConversion>())
    }

    @Test
    fun `updating to a source application without access should throw forbidden and change nothing`() {
        whenever(valueConversionRepository.findForUpdateById(1L)).thenReturn(stored())

        assertThrows<SourceApplicationForbiddenException> {
            service.update(1L, request(fromApplicationId = 3L), ACCESS_TO_2)
        }

        verify(valueConversionMapper, never()).updateEntity(any(), any())
        verify(valueConversionRepository, never()).save(any<ValueConversion>())
    }

    @Test
    fun `deleting existing value conversion should delete the locked row`() {
        val valueConversion = stored()
        whenever(valueConversionRepository.findForUpdateById(1L)).thenReturn(valueConversion)

        service.delete(1L, ACCESS_TO_2)

        verify(valueConversionRepository).delete(valueConversion)
    }

    @Test
    fun `deleting a non existing or inaccessible value conversion should throw not found and delete nothing`() {
        whenever(valueConversionRepository.findForUpdateById(1L)).thenReturn(null)
        whenever(valueConversionRepository.findForUpdateById(2L)).thenReturn(stored(id = 2L))

        assertThrows<ValueConversionNotFoundException> { service.delete(1L, ACCESS_TO_2) }
        assertThrows<ValueConversionNotFoundException> { service.delete(2L) { false } }

        verify(valueConversionRepository, never()).delete(any<ValueConversion>())
    }

    private fun stored(
        id: Long = 1L,
        fromApplicationId: Long? = 2L,
    ) = ValueConversion(
        id = id,
        displayName = "displayName",
        fromApplicationId = fromApplicationId,
        fromTypeId = "fromTypeId",
        toApplicationId = "toApplicationId",
        toTypeId = "toTypeId",
        convertingMap = hashMapOf("A" to "B"),
    )

    private fun request(fromApplicationId: Long) =
        ValueConversionRequest(
            displayName = "displayName",
            fromApplicationId = fromApplicationId,
            fromTypeId = "fromTypeId",
            toApplicationId = "toApplicationId",
            toTypeId = "toTypeId",
            convertingMap = mapOf("A" to "B"),
        )

    private companion object {
        val ACCESS_TO_2: (Long) -> Boolean = { it == 2L }
    }
}
