package com.example;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import software.amazon.awssdk.core.internal.http.loader.DefaultSdkHttpClientBuilder;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.SdkHttpClient;
import software.amazon.awssdk.http.SdkHttpConfigurationOption;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.CreateTableRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import software.amazon.awssdk.services.sts.StsClient;
import software.amazon.awssdk.utils.AttributeMap;

public class EmulatorDemo {

    public static void main(String[] args) {

        final AttributeMap attributeMap = AttributeMap.builder()
            .put(SdkHttpConfigurationOption.TRUST_ALL_CERTIFICATES, true)
            .build();
        final SdkHttpClient sdkHttpClient = new DefaultSdkHttpClientBuilder().buildWithDefaults(attributeMap);

        // 1. 接続先確認
        try (StsClient sts = StsClient.builder().httpClient(sdkHttpClient).build()) {
            var identity = sts.getCallerIdentity();
            System.out.println("Connected Account: " + identity.account());
        }

        // 2. S3 の操作
        String bucketName = "java-demo-bucket";
        String key = "hello.txt";

        // sdkHttpClientとforcePathStyleはローカル特有。(127.0.0.1アクセスだと問題ないか・・・ )
        try (S3Client s3 = S3Client.builder().httpClient(sdkHttpClient).forcePathStyle(true).build()) {
            s3.createBucket(CreateBucketRequest.builder().bucket(bucketName).build());

            s3.putObject(
                PutObjectRequest.builder().bucket(bucketName).key(key).build(),
                RequestBody.fromString("Hello from Java SDK 2.x!", StandardCharsets.UTF_8)
            );

            String downloaded = s3.getObjectAsBytes(
                GetObjectRequest.builder().bucket(bucketName).key(key).build()
            ).asUtf8String();

            System.out.println("S3 Content: " + downloaded);
        }

        // 3. DynamoDB の操作
        String tableName = "java-demo-table";

        try (DynamoDbClient ddb = DynamoDbClient.builder().httpClient(sdkHttpClient).build()) {
            ddb.createTable(CreateTableRequest.builder()
                .tableName(tableName)
                .attributeDefinitions(AttributeDefinition.builder()
                    .attributeName("id")
                    .attributeType(ScalarAttributeType.S)
                    .build())
                .keySchema(KeySchemaElement.builder()
                    .attributeName("id")
                    .keyType(KeyType.HASH)
                    .build())
                .billingMode(BillingMode.PAY_PER_REQUEST)
                .build());

            ddb.waiter().waitUntilTableExists(b -> b.tableName(tableName));

            ddb.putItem(PutItemRequest.builder()
                .tableName(tableName)
                .item(Map.of(
                    "id", AttributeValue.fromS("item-1"),
                    "message", AttributeValue.fromS("Hello DynamoDB!")
                ))
                .build());

            var response = ddb.getItem(GetItemRequest.builder()
                .tableName(tableName)
                .key(Map.of("id", AttributeValue.fromS("item-1")))
                .build());

            System.out.println("DynamoDB Item: " + response.item().get("message").s());
        }

        // 4. SQS の操作
        String queueName = "java-demo-queue";

        try (SqsClient sqs = SqsClient.builder().httpClient(sdkHttpClient).build()) {
            // キューの作成
            String queueUrl = sqs.createQueue(CreateQueueRequest.builder()
                .queueName(queueName)
                .build()).queueUrl();

            // メッセージの送信
            sqs.sendMessage(SendMessageRequest.builder()
                .queueUrl(queueUrl)
                .messageBody("Hello SQS from Java!")
                .build());

            // メッセージの受信
            var messages = sqs.receiveMessage(ReceiveMessageRequest.builder()
                .queueUrl(queueUrl)
                .maxNumberOfMessages(1)
                .waitTimeSeconds(1)
                .build()).messages();

            for (var msg : messages) {
                System.out.println("SQS Message: " + msg.body());

                // 処理完了後にメッセージを削除
                sqs.deleteMessage(DeleteMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .receiptHandle(msg.receiptHandle())
                    .build());
            }
        }
    }
}



