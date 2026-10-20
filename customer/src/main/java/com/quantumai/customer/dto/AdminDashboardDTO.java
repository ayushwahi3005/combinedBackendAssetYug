package com.quantumai.customer.dto;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Aggregated payload for Super Admin home screen. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminDashboardDTO {

  @Builder.Default private List<List<String>> kpis = new ArrayList<>();
  @Builder.Default private List<AdminCustomerRowDTO> customers = new ArrayList<>();
  @Builder.Default private List<AdminUserRowDTO> users = new ArrayList<>();
  @Builder.Default private List<AdminPlanRowDTO> plans = new ArrayList<>();
  @Builder.Default private List<AdminInvoiceRowDTO> invoices = new ArrayList<>();
  @Builder.Default private List<List<String>> audit = new ArrayList<>();
  private ChartSeriesDTO monthly;
  private ChartSeriesDTO growth;
  private ChartSeriesDTO planDistribution;
  private ChartSeriesDTO revenueByCountry;
  private ChartSeriesDTO usage;
  private BillingSummaryDTO billing;
  private long activeUsers;
  private long inactiveUsers;

  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class AdminCustomerRowDTO {
    private long id;
    private String name;
    private String contact;
    private String email;
    private String country;
    private String state;
    private String plan;
    private String model;
    private long users;
    private long seats;
    private long assets;
    private long inspections;
    private double mrr;
    private String billing;
    private String status;
  }

  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class AdminUserRowDTO {
    private String id;
    private String name;
    private String email;
    private String company;
    private String role;
    private String status;
    private String lastActivity;
  }

  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class AdminPlanRowDTO {
    private String id;
    private String name;
    private String model;
    private double perUser;
    private double platformFee;
    private String interval;
    private String status;
    private String description;
    private String features;
  }

  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class AdminInvoiceRowDTO {
    private String no;
    private String customer;
    private double amount;
    private String date;
    private String status;
  }

  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class ChartSeriesDTO {
    @Builder.Default private List<String> labels = new ArrayList<>();
    @Builder.Default private List<Double> values = new ArrayList<>();
  }

  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class BillingSummaryDTO {
    private double outstanding;
    private long failedCount;
    private double collected;
    private long outstandingInvoices;
  }
}
