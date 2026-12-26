package mahmoudrihem.budget.decisionservice.expense;

import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;

@Configuration
public class ExpenseKafkaConfiguration {
    @Bean
    DefaultErrorHandler expenseSubmissionErrorHandler(
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${decision-service.expense.kafka.dead-letter-topic}") String deadLetterTopic
    ) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                kafkaTemplate, (record, exception) -> new TopicPartition(deadLetterTopic, record.partition())
        );
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(3);
        backOff.setInitialInterval(1000L);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(4000L);
        return new DefaultErrorHandler(recoverer, backOff);
    }

    @Bean
    DefaultErrorHandler expenseAllocationEventErrorHandler(
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${decision-service.expense.kafka.allocation-dead-letter-topic}") String deadLetterTopic
    ) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                kafkaTemplate, (record, exception) -> new TopicPartition(deadLetterTopic, record.partition())
        );
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(3);
        backOff.setInitialInterval(1000L);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(4000L);
        return new DefaultErrorHandler(recoverer, backOff);
    }

    @Bean
    ConcurrentKafkaListenerContainerFactory<Object, Object> expenseSubmissionKafkaListenerContainerFactory(
            ConsumerFactory<Object, Object> consumerFactory,
            @Qualifier("expenseSubmissionErrorHandler") DefaultErrorHandler expenseSubmissionErrorHandler
    ) {
        ConcurrentKafkaListenerContainerFactory<Object, Object> factory = new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(expenseSubmissionErrorHandler);
        return factory;
    }

    @Bean
    ConcurrentKafkaListenerContainerFactory<Object, Object> expenseAllocationKafkaListenerContainerFactory(
            ConsumerFactory<Object, Object> consumerFactory,
            @Qualifier("expenseAllocationEventErrorHandler") DefaultErrorHandler expenseAllocationEventErrorHandler
    ) {
        ConcurrentKafkaListenerContainerFactory<Object, Object> factory = new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(expenseAllocationEventErrorHandler);
        return factory;
    }
}
