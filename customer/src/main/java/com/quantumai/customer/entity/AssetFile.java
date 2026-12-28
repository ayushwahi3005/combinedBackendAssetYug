package com.quantumai.customer.entity;

import lombok.Data;

import java.time.LocalDateTime;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@Document
public class AssetFile {

  @Id private String id;
  private String assetId;
  private String fileName;
  private LocalDateTime uploadDateTime;
  private byte[] file;
  private String s3Key;
  private String contentType;
  private Long companyId;
  private String uploadedBy;

  private String createdBy;
  private String lastUpdatedBy;
}
