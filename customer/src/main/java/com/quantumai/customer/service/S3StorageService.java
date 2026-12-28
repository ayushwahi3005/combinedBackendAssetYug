package com.quantumai.customer.service;

import java.util.UUID;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

@Service
public class S3StorageService {

  private final S3Client s3Client;
  private final String bucket;
  private final String publicBaseUrl;
  private final String region;

  public S3StorageService(
      @Value("${AWS_S3_BUCKET:}") String bucket,
      @Value("${AWS_REGION:us-east-1}") String region,
      @Value("${AWS_S3_PUBLIC_BASE_URL:}") String publicBaseUrl) {
    this.bucket = bucket;
    this.region = region;
    this.publicBaseUrl = trimTrailingSlash(publicBaseUrl);
    this.s3Client = S3Client.builder().region(Region.of(region)).build();
  }

  @PreDestroy
  public void close() {
    s3Client.close();
  }

  public String upload(String key, byte[] content, String contentType) {
    requireBucket();
    s3Client.putObject(
        PutObjectRequest.builder()
            .bucket(bucket)
            .key(key)
            .contentType(contentType)
            .build(),
        RequestBody.fromBytes(content));
    return publicUrl(key);
  }

  public byte[] download(String key) {
    requireBucket();
    ResponseBytes<GetObjectResponse> response =
        s3Client.getObjectAsBytes(
            GetObjectRequest.builder().bucket(bucket).key(key).build());
    return response.asByteArray();
  }

  public void delete(String key) {
    requireBucket();
    s3Client.deleteObject(
        DeleteObjectRequest.builder().bucket(bucket).key(key).build());
  }

  public String publicUrl(String key) {
    String base =
        publicBaseUrl.isEmpty()
            ? "https://" + bucket + ".s3." + region + ".amazonaws.com"
            : publicBaseUrl;
    return base + "/" + key;
  }

  public String keyFromPublicUrl(String url) {
    if (url == null || bucket.isBlank()) {
      return null;
    }

    String keyPrefix = publicUrl("").replaceAll("/$", "");
    if (!url.startsWith(keyPrefix + "/")) {
      return null;
    }
    return url.substring(keyPrefix.length() + 1);
  }

  public String newKey(String prefix, String fileName) {
    return prefix + "/" + UUID.randomUUID() + "-" + safeFileName(fileName);
  }

  private void requireBucket() {
    if (bucket.isBlank()) {
      throw new IllegalStateException("AWS_S3_BUCKET must be configured to store files");
    }
  }

  private String safeFileName(String fileName) {
    String name = fileName == null ? "upload" : fileName.replace('\\', '/');
    int lastSlash = name.lastIndexOf('/');
    name = lastSlash >= 0 ? name.substring(lastSlash + 1) : name;
    name = name.replaceAll("[^A-Za-z0-9._-]", "_");
    return name.isBlank() ? "upload" : name;
  }

  private static String trimTrailingSlash(String value) {
    if (value == null || value.isBlank()) {
      return "";
    }
    return value.replaceAll("/+$", "");
  }
}
