package no.novari.flyt.catalog.legacy

import no.novari.flyt.catalog.CatalogIntegrationTest
import no.novari.flyt.catalog.integration.persistence.IntegrationRepository
import no.novari.flyt.catalog.integration.persistence.entity.Integration
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.kafka.core.DefaultKafkaConsumerFactory
import org.springframework.kafka.core.DefaultKafkaProducerFactory
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer
import org.springframework.kafka.listener.ContainerProperties
import org.springframework.kafka.requestreply.ReplyingKafkaTemplate
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * A request as altinn-gateway, digisak-gateway and vigo-gateway send it through fint-kafka: JSON on the request topic,
 * with the reply topic and correlation ID set by `ReplyingKafkaTemplate`. The reply must be the JSON they read.
 */
class LegacyIntegrationReplyTest : CatalogIntegrationTest() {
    @Autowired
    private lateinit var integrationRepository: IntegrationRepository

    @Autowired
    private lateinit var jsonMapper: JsonMapper

    @Value("\${spring.embedded.kafka.brokers}")
    private lateinit var brokers: String

    private lateinit var requester: ReplyingKafkaTemplate<String, String, String>

    @BeforeEach
    fun startRequester() {
        requester =
            ReplyingKafkaTemplate(
                DefaultKafkaProducerFactory(
                    mapOf<String, Any>(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG to brokers),
                    StringSerializer(),
                    StringSerializer(),
                ),
                ConcurrentMessageListenerContainer(
                    DefaultKafkaConsumerFactory(
                        mapOf<String, Any>(
                            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to brokers,
                            ConsumerConfig.GROUP_ID_CONFIG to "test-gateway",
                            ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
                        ),
                        StringDeserializer(),
                        StringDeserializer(),
                    ),
                    ContainerProperties(REPLY_TOPIC),
                ),
            ).apply {
                setDefaultReplyTimeout(Duration.ofSeconds(30))
                start()
            }
    }

    @AfterEach
    fun stopRequester() = requester.stop()

    @Test
    fun `replies with the integration, and null when it is unknown`() {
        val integrationId = "legacy-${UUID.randomUUID()}"
        val saved =
            integrationRepository.save(
                Integration(
                    sourceApplicationId = 5,
                    sourceApplicationIntegrationId = integrationId,
                    destination = "arkiv",
                    state = Integration.State.ACTIVE,
                    activeConfigurationId = 100L,
                ),
            )

        val reply =
            jsonMapper.readTree(
                request("""{"sourceApplicationId":5,"sourceApplicationIntegrationId":"$integrationId"}"""),
            )

        assertThat(reply["id"].asLong()).isEqualTo(saved.id)
        assertThat(reply["sourceApplicationId"].asLong()).isEqualTo(5)
        assertThat(reply["sourceApplicationIntegrationId"].asString()).isEqualTo(integrationId)
        assertThat(reply["destination"].asString()).isEqualTo("arkiv")
        assertThat(reply["state"].asString()).isEqualTo("ACTIVE")
        assertThat(reply["activeConfigurationId"].asLong()).isEqualTo(100)
        assertThat(request("""{"sourceApplicationId":5,"sourceApplicationIntegrationId":"unknown"}""")).isNull()
    }

    private fun request(json: String): String? =
        requester.sendAndReceive(ProducerRecord(REQUEST_TOPIC, json)).get(30, TimeUnit.SECONDS).value()

    private companion object {
        const val REQUEST_TOPIC =
            "test-no.flyt.request.integration.by.source-application-id-and-source-application-integration-id"
        const val REPLY_TOPIC = "test-no.flyt.reply.test-gateway.integration"
    }
}
