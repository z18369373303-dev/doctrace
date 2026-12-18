package com.sdmu.kb.async;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ 交换机、队列、死信队列配置。
 * 仅在 app.async.enabled=true 时生效，否则不会建立 RabbitMQ 连接。
 *
 * 路由策略：
 *   doc.index        → 处理新文档解析
 *   doc.index.dlq    → 处理失败任务（指数退避重试）
 *   doc.remove       → 处理文档删除（清理索引）
 */
@Configuration
@ConditionalOnProperty(name = "app.async.enabled", havingValue = "true")
public class RabbitMQConfig {

    public static final String EXCHANGE = "kb.exchange";

    public static final String QUEUE_DOC_INDEX = "kb.queue.doc.index";
    public static final String QUEUE_DOC_INDEX_DLQ = "kb.queue.doc.index.dlq";
    public static final String QUEUE_DOC_REMOVE = "kb.queue.doc.remove";

    public static final String ROUTING_DOC_INDEX = "doc.index";
    public static final String ROUTING_DOC_INDEX_DLQ = "doc.index.dlq";
    public static final String ROUTING_DOC_REMOVE = "doc.remove";

    public static final String DLX_EXCHANGE = "kb.dlx.exchange";

    @Bean
    public DirectExchange kbExchange() {
        return new DirectExchange(EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange dlxExchange() {
        return new DirectExchange(DLX_EXCHANGE, true, false);
    }

    /** 主队列：消费失败直接进 DLX（basicReject requeue=false） */
    @Bean
    public Queue docIndexQueue() {
        return QueueBuilder.durable(QUEUE_DOC_INDEX)
                .withArgument("x-dead-letter-exchange", DLX_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", ROUTING_DOC_INDEX_DLQ)
                .build();
    }

    /** 死信队列：接收主队列无法处理的任务，由单独消费者按策略重试 */
    @Bean
    public Queue docIndexDlqQueue() {
        return QueueBuilder.durable(QUEUE_DOC_INDEX_DLQ).build();
    }

    @Bean
    public Queue docRemoveQueue() {
        return QueueBuilder.durable(QUEUE_DOC_REMOVE)
                .withArgument("x-dead-letter-exchange", DLX_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", ROUTING_DOC_INDEX_DLQ)
                .build();
    }

    @Bean
    public Binding docIndexBinding() {
        return BindingBuilder.bind(docIndexQueue()).to(kbExchange()).with(ROUTING_DOC_INDEX);
    }

    @Bean
    public Binding docIndexDlqBinding() {
        return BindingBuilder.bind(docIndexDlqQueue()).to(dlxExchange()).with(ROUTING_DOC_INDEX_DLQ);
    }

    @Bean
    public Binding docRemoveBinding() {
        return BindingBuilder.bind(docRemoveQueue()).to(kbExchange()).with(ROUTING_DOC_REMOVE);
    }
}
