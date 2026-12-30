package com.quantumai.customer.entity;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@Document
public class AssetInspectionFrequency {

  @Id private String id;
  private String assetId;
  private Long companyId;
  private String inspectionTemplateId;
  private String inspectionTemplateName;
  private Integer numberOfDays;
  private String lastInspectionDate;
  private String nextInspectionDate;
  private StatusEnum status;
}
