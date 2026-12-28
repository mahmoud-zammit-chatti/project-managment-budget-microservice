package mahmoudrihem.budget.auditservice.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
public class KafkaConfig {
    @Bean
    public NewTopic auditTopic(@Value("${audit.kafka.topic}") String topic) {
        return new NewTopic(topic, 3, (short) 1);
    }

    @Bean
    public NewTopic auditDeadLetterTopic(@Value("${audit.kafka.dead-letter-topic}") String topic) {
        return new NewTopic(topic, 3, (short) 1);
    }

    @Bean
    public DefaultErrorHandler auditErrorHandler(KafkaTemplate<String, String> template,
            @Value("${audit.kafka.dead-letter-topic}") String deadLetterTopic,
            @Value("${audit.kafka.retry-delay-ms}") long delay,
            @Value("${audit.kafka.retries}") long retries) {
        var recoverer = new DeadLetterPublishingRecoverer(template,
                (record, exception) -> new TopicPartition(deadLetterTopic, -1));
        recoverer.setFailIfSendResultIsError(true);
        return new DefaultErrorHandler(recoverer, new FixedBackOff(delay, retries));
    }
}
