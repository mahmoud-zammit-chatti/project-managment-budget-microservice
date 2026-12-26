package mahmoudrihembaha.budget.expenseservice.config;

import mahmoudrihembaha.budget.expenseservice.exception.ExpenseRuleViolation;
import mahmoudrihembaha.budget.expenseservice.kafka.KafkaTopics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import java.util.ArrayList;
import java.util.List;

@Configuration
public class KafkaConfig {

    @Bean
    public KafkaAdmin.NewTopics expenseTopics(@Value("${audit.kafka.topic}") String auditTopic) {
        List<String> names = new ArrayList<>(List.of(
            KafkaTopics.SUBMITTED, KafkaTopics.ALLOCATION_EVENTS, KafkaTopics.SPENDING_UPDATED,
            KafkaTopics.SPENDING_FINALIZED, KafkaTopics.LIFECYCLE, auditTopic
        ));
        for (String incoming : KafkaTopics.INCOMING) {
            names.add(incoming);
            names.add(incoming + ".DLT");
        }
        return new KafkaAdmin.NewTopics(names.stream()
            .map(name -> TopicBuilder.name(name).partitions(3).replicas(1).build())
            .toArray(NewTopic[]::new));
    }

    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafka) {
        var recoverer = new DeadLetterPublishingRecoverer(kafka);
        recoverer.setFailIfSendResultIsError(true);
        var handler = new DefaultErrorHandler(recoverer, new FixedBackOff(1000, 3));
        handler.addNotRetryableExceptions(IllegalArgumentException.class, ExpenseRuleViolation.class);
        return handler;
    }
}