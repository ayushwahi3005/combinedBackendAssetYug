package com.quantumai.customer.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ImportHistoryDTO {

  private String id;
  private String fileName;
  /** UTC value from Mongo; not exposed in API JSON. */
  @JsonIgnore
  private LocalDateTime date;
  /** Company-local date/time with timezone label for API JSON field {@code date}. */
  @JsonProperty("date")
  private String dateFormatted;
  private String status;
  private Long complete;
  private String recordType;
  private String message;
  private String executedBy;
  private Long companyId;
  private Boolean hasErrorReport;
  private String errorReportFileName;

  private String createdBy;
  private String lastUpdatedBy;
}
