package com.ones.api.adapters.outbound.aws;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ones.api.application.photobatches.ports.PhotoBatchProcessingQueue;

import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

@Component
public class SqsPhotoBatchProcessingQueue implements PhotoBatchProcessingQueue {
    private final SqsClient sqsClient;
    private final ObjectMapper objectMapper;
    private final String queueUrl;

    public SqsPhotoBatchProcessingQueue(
            SqsClient sqsClient,
            ObjectMapper objectMapper,
            @Value("${ones.sqs.photo-batch-import-queue-url:}") String queueUrl
    ) {
        this.sqsClient = sqsClient;
        this.objectMapper = objectMapper;
        this.queueUrl = queueUrl;
    }

    @Override
    public void enqueue(Job job) {
        if (queueUrl == null || queueUrl.isBlank()) {
            throw new IllegalStateException("Photo batch import queue is not configured");
        }
        try {
            sqsClient.sendMessage(SendMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .messageBody(objectMapper.writeValueAsString(job))
                    .messageGroupId(job.batchId())
                    .messageDeduplicationId(job.batchId())
                    .build());
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Failed to serialize photo batch job", e);
        }
    }
}
