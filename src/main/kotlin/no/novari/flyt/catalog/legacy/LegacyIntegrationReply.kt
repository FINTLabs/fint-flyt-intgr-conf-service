package no.novari.flyt.catalog.legacy

import no.novari.flyt.catalog.integration.application.IntegrationService
import org.apache.kafka.clients.admin.NewTopic
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.config.TopicConfig
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.config.TopicBuilder
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.support.KafkaHeaders
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.readValue
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * The Kafka request/reply from fint-kafka, kept for altinn-gateway, digisak-gateway and vigo-gateway, which still ask
 * for an integration over Kafka. Same topic, topic config and consumer group as before. Remove it, the topic and the
 * consumer group with FFS-2400 when the three gateways use HTTP.
 */
@Configuration
class LegacyIntegrationRequestTopicConfiguration {
    @Bean
    fun legacyIntegrationRequestTopic(
        @Value("\${novari.kafka.topic.org-id}") orgId: String,
        @Value("\${novari.kafka.topic.domain-context}") domainContext: String,
        @Value("\${novari.kafka.topic.default-replicas:2}") replicas: Int,
    ): NewTopic =
        TopicBuilder
            .name(
                "$orgId.$domainContext.request.integration.by." +
                    "source-application-id-and-source-application-integration-id",
            ).partitions(1)
            .replicas(replicas)
            .config(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_DELETE)
            .config(TopicConfig.RETENTION_MS_CONFIG, Duration.ofMinutes(5).toMillis().toString())
            .config(TopicConfig.SEGMENT_MS_CONFIG, Duration.ofHours(6).toMillis().toString())
            .build()
}

@Component
class LegacyIntegrationReplier(
    private val integrationService: IntegrationService,
    private val kafkaTemplate: KafkaTemplate<String, Any>,
    private val jsonMapper: JsonMapper,
) {
    /** The reply is the integration, or `null` when it is unknown or the request is incomplete, as before. */
    @KafkaListener(topics = ["#{@legacyIntegrationRequestTopic.name()}"])
    fun reply(request: ConsumerRecord<String, String>) {
        val params = jsonMapper.readValue<IntegrationRequest>(request.value())
        val integration =
            params.sourceApplicationId?.let { sourceApplicationId ->
                params.sourceApplicationIntegrationId?.let { sourceApplicationIntegrationId ->
                    integrationService.findIntegrationBySourceApplicationIdAndSourceApplicationIntegrationId(
                        sourceApplicationId,
                        sourceApplicationIntegrationId,
                    )
                }
            }
        // Wait for Kafka, so a failed reply goes to the listener's error handling instead of the request being acknowledged.
        kafkaTemplate.send(replyTo(request, integration)).get(REPLY_SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }

    private data class IntegrationRequest(
        val sourceApplicationId: Long? = null,
        val sourceApplicationIntegrationId: String? = null,
    )
}

/** A reply as fint-kafka's `ReplyingKafkaTemplate` expects it: to the request's reply topic, with its correlation ID. */
internal fun replyTo(
    request: ConsumerRecord<String, String>,
    value: Any?,
): ProducerRecord<String, Any> =
    ProducerRecord<String, Any>(
        String(request.headers().lastHeader(KafkaHeaders.REPLY_TOPIC).value()),
        null,
        request.key(),
        value,
    ).apply {
        headers().add(KafkaHeaders.CORRELATION_ID, request.headers().lastHeader(KafkaHeaders.CORRELATION_ID).value())
    }

private const val REPLY_SEND_TIMEOUT_SECONDS = 10L
