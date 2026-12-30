package com.quantumai.customer.dto;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.Data;

@Data
public class InspectionAnalyticsDTO {

  @Data
  public static class Filters {
    private String customer;
    private String category;
    private String location;
    private String template;
    private String checkInOut;
    private String period;
  }

  @Data
  public static class AssetQuery {
    private String status = "all";
    private String daysMode = "Any";
    private Integer from;
    private Integer to;
    private String search = "";
    private String sortDir = "asc";
    private int page = 1;
    private int pageSize = 50;
    private Filters filters = new Filters();
  }

  @Data
  public static class KpiSummary {
    private long assetsWithSetup;
    private long templateSchedules;
    private long overdue;
    private long overdueAssets;
    private long overdueDeltaVsLastWeek;
    private long dueIn7;
    private long dueIn7Assets;
    private long due8to30;
    private long due8to30Assets;
    private long dueOver30;
    private long upToDateAssets;
    private double compliance;
  }

  @Data
  public static class StatusSlice {
    private String label;
    private long value;
    private int percent;
    private String color;

    public StatusSlice() {}

    public StatusSlice(String label, long value, int percent, String color) {
      this.label = label;
      this.value = value;
      this.percent = percent;
      this.color = color;
    }
  }

  @Data
  public static class ComingDueBar {
    private String label;
    private long value;
    private String kind;

    public ComingDueBar() {}

    public ComingDueBar(String label, long value, String kind) {
      this.label = label;
      this.value = value;
      this.kind = kind;
    }
  }

  @Data
  public static class AgingRow {
    private String label;
    private long value;
    private String color;

    public AgingRow() {}

    public AgingRow(String label, long value, String color) {
      this.label = label;
      this.value = value;
      this.color = color;
    }
  }

  @Data
  public static class OverdueAging {
    private List<AgingRow> rows = new ArrayList<>();
    private long checkedOutCount;
  }

  @Data
  public static class TemplateStat {
    private String template;
    private int everyDays;
    private long assets;
    private long overdue;
    private long dueSoon;
    private double compliance;
  }

  @Data
  public static class CustomerStat {
    private String customer;
    private long assets;
    private long overdue;
    private long dueSoon;
    private long oldestOverdueDays;
  }

  @Data
  public static class InspectionAssetRow {
    private Integer id;
    private String assetName;
    private String customer;
    private String template;
    private String lastInspection;
    private String nextInspection;
    private long daysUntilDue;
    private String status;
    private String checkedState;
    private String lastHandledBy;
  }

  @Data
  public static class PagedAssets {
    private List<InspectionAssetRow> items = new ArrayList<>();
    private long total;
  }

  @Data
  public static class Dashboard {
    private Map<String, List<String>> filterOptions = new HashMap<>();
    private KpiSummary summary = new KpiSummary();
    private List<StatusSlice> statusBreakdown = new ArrayList<>();
    private List<ComingDueBar> comingDue = new ArrayList<>();
    private OverdueAging overdueAging = new OverdueAging();
    private List<TemplateStat> templateStats = new ArrayList<>();
    private List<CustomerStat> topCustomers = new ArrayList<>();
    private String lastUpdated;
  }
}
