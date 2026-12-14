package no.novari.flyt.catalog.template

import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
class ArchiveTemplateConfiguration {
    @Bean
    fun archiveReferenceTemplateFactory(
        @Value("\${novari.flyt.catalog.template.archive.fint-base-url}") baseUrl: String,
    ): ReferenceTemplateFactory = ReferenceTemplateFactory(baseUrl)
}
