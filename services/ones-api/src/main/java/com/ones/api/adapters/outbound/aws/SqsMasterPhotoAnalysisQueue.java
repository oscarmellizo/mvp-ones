package com.ones.api.adapters.outbound.aws;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ones.api.application.masterevents.ports.MasterPhotoAnalysisQueue;

import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

@Component
public class SqsMasterPhotoAnalysisQueue implements MasterPhotoAnalysisQueue {
    private final SqsClient sqsClient;
    private final ObjectMapper objectMapper;
    private final String queueUrl;

    public SqsMasterPhotoAnalysisQueue(
            SqsClient sqsClient,
            ObjectMapper objectMapper,
            @Value("${ones.sqs.master-pipeline-queue-url:}") String queueUrl
    ) {
        this.sqsClient = sqsClient;
        this.objectMapper = objectMapper;
        this.queueUrl = queueUrl;
    }

    @Override
    public void enqueue(Job job) {
        if (queueUrl == null || queueUrl.isBlank()) {
            throw new IllegalStateException("Master photo pipeline queue is not configured");
        }
        try {
            sqsClient.sendMessage(SendMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .messageBody(objectMapper.writeValueAsString(new DetectJob(
                            "detect", job.masterEventId(), job.photoId(),
                            job.s3KeyOriginal(), job.capturedAt())))
                    .build());
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Failed to serialize Master photo job", e);
        }
    }

    private record DetectJob(
            String type,
            String masterEventId,
            String photoId,
            String s3KeyOriginal,
            String capturedAt
    ) {
    }
}
