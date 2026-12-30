package com.quantumai.customer.service;

import com.quantumai.customer.dto.InspectionAnalyticsDTO;
import com.quantumai.customer.dto.InspectionAnalyticsDTO.AgingRow;
import com.quantumai.customer.dto.InspectionAnalyticsDTO.AssetQuery;
import com.quantumai.customer.dto.InspectionAnalyticsDTO.ComingDueBar;
import com.quantumai.customer.dto.InspectionAnalyticsDTO.CustomerStat;
import com.quantumai.customer.dto.InspectionAnalyticsDTO.Dashboard;
import com.quantumai.customer.dto.InspectionAnalyticsDTO.Filters;
import com.quantumai.customer.dto.InspectionAnalyticsDTO.InspectionAssetRow;
import com.quantumai.customer.dto.InspectionAnalyticsDTO.KpiSummary;
import com.quantumai.customer.dto.InspectionAnalyticsDTO.OverdueAging;
import com.quantumai.customer.dto.InspectionAnalyticsDTO.PagedAssets;
import com.quantumai.customer.dto.InspectionAnalyticsDTO.StatusSlice;
import com.quantumai.customer.dto.InspectionAnalyticsDTO.TemplateStat;
import com.quantumai.customer.entity.AssetCheckInOut;
import com.quantumai.customer.entity.AssetCheckInOutDetails;
import com.quantumai.customer.entity.AssetInspectionFrequency;
import com.quantumai.customer.entity.Assets;
import com.quantumai.customer.repository.AssetCheckInOutRepository;
import com.quantumai.customer.repository.AssetInspectionFrequencyRepository;
import com.quantumai.customer.repository.AssetsRepository;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class InspectionAnalyticsServiceImpl implements InspectionAnalyticsService {

  private static final int DUE_SOON_DAYS = 30;
  private static final DateTimeFormatter WEEK_LABEL = DateTimeFormatter.ofPattern("MMM d", Locale.US);

  @Autowired private AssetInspectionFrequencyRepository frequencyRepository;
  @Autowired private AssetsRepository assetsRepository;
  @Autowired private AssetCheckInOutRepository checkInOutRepository;

  @Override
  public Dashboard getDashboard(Long companyId, Filters filters) {
    List<Row> rows = buildRows(companyId, filters == null ? new Filters() : filters);
    Dashboard dashboard = new Dashboard();
    dashboard.setFilterOptions(buildFilterOptions(companyId));
    dashboard.setSummary(buildSummary(rows));
    dashboard.setStatusBreakdown(buildStatusBreakdown(rows));
    dashboard.setComingDue(buildComingDue(rows, filters));
    dashboard.setOverdueAging(buildOverdueAging(rows));
    dashboard.setTemplateStats(buildTemplateStats(rows));
    dashboard.setTopCustomers(buildTopCustomers(rows));
    dashboard.setLastUpdated(LocalDateTime.now().toString());
    return dashboard;
  }

  @Override
  public PagedAssets getAssets(Long companyId, AssetQuery query) {
    if (query == null) {
      query = new AssetQuery();
    }
    Filters filters = query.getFilters() == null ? new Filters() : query.getFilters();
    List<Row> rows = buildRows(companyId, filters);

    String status = query.getStatus() == null ? "all" : query.getStatus();
    String daysMode = query.getDaysMode() == null ? "Any" : query.getDaysMode();
    String term = query.getSearch() == null ? "" : query.getSearch().trim().toLowerCase(Locale.ROOT);
    Integer from = query.getFrom();
    Integer to = query.getTo();

    List<Row> filtered =
        rows.stream()
            .filter(r -> "all".equalsIgnoreCase(status) || status.equals(r.status))
            .filter(r -> matchesDaysMode(r.daysUntilDue, daysMode))
            .filter(r -> from == null || r.daysUntilDue >= from)
            .filter(r -> to == null || r.daysUntilDue <= to)
            .filter(
                r ->
                    term.isEmpty()
                        || containsIgnoreCase(r.assetName, term)
                        || containsIgnoreCase(r.customer, term)
                        || containsIgnoreCase(r.template, term))
            .sorted(
                Comparator.comparing(
                    (Row r) -> r.nextInspection == null ? "" : r.nextInspection,
                    "desc".equalsIgnoreCase(query.getSortDir())
                        ? Comparator.reverseOrder()
                        : Comparator.naturalOrder()))
            .collect(Collectors.toList());

    int page = Math.max(1, query.getPage());
    int pageSize = Math.max(1, query.getPageSize());
    int start = (page - 1) * pageSize;
    List<InspectionAssetRow> items =
        filtered.stream().skip(start).limit(pageSize).map(this::toAssetRow).collect(Collectors.toList());

    PagedAssets paged = new PagedAssets();
    paged.setItems(items);
    paged.setTotal(filtered.size());
    return paged;
  }

  private Map<String, List<String>> buildFilterOptions(Long companyId) {
    List<Assets> assets = assetsRepository.findByCompanyId(companyId);
    List<AssetInspectionFrequency> frequencies = frequencyRepository.findByCompanyId(companyId);

    Set<String> customers = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    Set<String> categories = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    Set<String> locations = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    Set<String> templates = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);

    Set<String> assetIdsWithSetup =
        frequencies.stream()
            .map(AssetInspectionFrequency::getAssetId)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());

    for (Assets asset : assets) {
      if (!assetIdsWithSetup.contains(asset.getId())) {
        continue;
      }
      if (hasText(asset.getCustomer())) {
        customers.add(asset.getCustomer());
      }
      if (hasText(asset.getCategory())) {
        categories.add(asset.getCategory());
      }
      if (hasText(asset.getLocation())) {
        locations.add(asset.getLocation());
      }
    }
    for (AssetInspectionFrequency frequency : frequencies) {
      if (hasText(frequency.getInspectionTemplateName())) {
        templates.add(frequency.getInspectionTemplateName());
      }
    }

    Map<String, List<String>> options = new LinkedHashMap<>();
    options.put("customers", new ArrayList<>(customers));
    options.put("categories", new ArrayList<>(categories));
    options.put("locations", new ArrayList<>(locations));
    options.put("templates", new ArrayList<>(templates));
    options.put("checkInOut", List.of("Checked In", "Checked Out"));
    return options;
  }

  private List<Row> buildRows(Long companyId, Filters filters) {
    LocalDate today = LocalDate.now();

    Map<String, Assets> assetsById =
        assetsRepository.findByCompanyId(companyId).stream()
            .collect(Collectors.toMap(Assets::getId, a -> a, (a, b) -> a));
    Map<String, AssetCheckInOut> checkInByAssetId =
        checkInOutRepository.findByCompanyId(companyId).stream()
            .collect(Collectors.toMap(AssetCheckInOut::getAssetId, c -> c, (a, b) -> a));

    List<Row> rows = new ArrayList<>();
    for (AssetInspectionFrequency frequency : frequencyRepository.findByCompanyId(companyId)) {
      Assets asset = assetsById.get(frequency.getAssetId());
      if (asset == null) {
        continue;
      }
      if (hasText(filters.getCustomer()) && !filters.getCustomer().equals(asset.getCustomer())) {
        continue;
      }
      if (hasText(filters.getCategory()) && !filters.getCategory().equals(asset.getCategory())) {
        continue;
      }
      if (hasText(filters.getLocation()) && !filters.getLocation().equals(asset.getLocation())) {
        continue;
      }
      if (hasText(filters.getTemplate())
          && !filters.getTemplate().equals(frequency.getInspectionTemplateName())) {
        continue;
      }

      AssetCheckInOut checkInOut = checkInByAssetId.get(asset.getId());
      String checkedState =
          checkInOut != null && hasText(checkInOut.getStatus())
              ? checkInOut.getStatus()
              : "Checked In";
      if (hasText(filters.getCheckInOut()) && !filters.getCheckInOut().equals(checkedState)) {
        continue;
      }

      LocalDate next = parseDate(frequency.getNextInspectionDate());
      if (next == null) {
        continue;
      }
      long daysUntilDue = ChronoUnit.DAYS.between(today, next);

      Row row = new Row();
      row.assetMongoId = asset.getId();
      row.id = asset.getAssetId();
      row.assetName = asset.getName();
      row.customer = hasText(asset.getCustomer()) ? asset.getCustomer() : null;
      row.category = asset.getCategory();
      row.location = asset.getLocation();
      row.template =
          hasText(frequency.getInspectionTemplateName())
              ? frequency.getInspectionTemplateName()
              : "—";
      row.everyDays = frequency.getNumberOfDays() == null ? 0 : frequency.getNumberOfDays();
      row.lastInspection = dateOnly(frequency.getLastInspectionDate());
      row.nextInspection = next.toString();
      row.daysUntilDue = daysUntilDue;
      row.status = statusFor(daysUntilDue);
      row.checkedState = checkedState;
      row.lastHandledBy = resolveLastHandledBy(checkInOut);
      rows.add(row);
    }
    return rows;
  }

  private KpiSummary buildSummary(List<Row> rows) {
    KpiSummary summary = new KpiSummary();
    Set<String> assetsWithSetup = new HashSet<>();
    Set<String> overdueAssets = new HashSet<>();
    Set<String> dueIn7Assets = new HashSet<>();
    Set<String> due8to30Assets = new HashSet<>();
    Set<String> upToDateAssets = new HashSet<>();

    long overdue = 0;
    long overdueLastWeek = 0;
    long dueIn7 = 0;
    long due8to30 = 0;
    long dueOver30 = 0;

    for (Row row : rows) {
      assetsWithSetup.add(row.assetMongoId);
      if (row.daysUntilDue < 0) {
        overdue++;
        overdueAssets.add(row.assetMongoId);
        if (row.daysUntilDue < -7) {
          overdueLastWeek++;
        }
      } else if (row.daysUntilDue <= 7) {
        dueIn7++;
        dueIn7Assets.add(row.assetMongoId);
      } else if (row.daysUntilDue <= 30) {
        due8to30++;
        due8to30Assets.add(row.assetMongoId);
      } else {
        dueOver30++;
        upToDateAssets.add(row.assetMongoId);
      }
    }

    summary.setAssetsWithSetup(assetsWithSetup.size());
    summary.setTemplateSchedules(rows.size());
    summary.setOverdue(overdue);
    summary.setOverdueAssets(overdueAssets.size());
    summary.setOverdueDeltaVsLastWeek(Math.max(0, overdue - overdueLastWeek));
    summary.setDueIn7(dueIn7);
    summary.setDueIn7Assets(dueIn7Assets.size());
    summary.setDue8to30(due8to30);
    summary.setDue8to30Assets(due8to30Assets.size());
    summary.setDueOver30(dueOver30);
    summary.setUpToDateAssets(upToDateAssets.size());
    summary.setCompliance(
        rows.isEmpty() ? 100.0 : round1(((double) (rows.size() - overdue) / rows.size()) * 100.0));
    return summary;
  }

  private List<StatusSlice> buildStatusBreakdown(List<Row> rows) {
    long upToDate = rows.stream().filter(r -> "Up to Date".equals(r.status)).count();
    long dueSoon = rows.stream().filter(r -> "Due Soon".equals(r.status)).count();
    long overdue = rows.stream().filter(r -> "Overdue".equals(r.status)).count();
    long total = Math.max(1, rows.size());
    return List.of(
        new StatusSlice("Up to Date", upToDate, percent(upToDate, total), "#2f8f6b"),
        new StatusSlice("Due Soon", dueSoon, percent(dueSoon, total), "#e0a200"),
        new StatusSlice("Overdue", overdue, percent(overdue, total), "#c5372c"));
  }

  private List<ComingDueBar> buildComingDue(List<Row> rows, Filters filters) {
    LocalDate today = LocalDate.now();
    LocalDate thisWeekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
    int weeks = Math.max(1, periodDays(filters == null ? null : filters.getPeriod()) / 7);
    List<ComingDueBar> bars = new ArrayList<>();
    long overdue = rows.stream().filter(r -> r.daysUntilDue < 0).count();
    bars.add(new ComingDueBar("Overdue", overdue, "overdue"));

    for (int i = 0; i < weeks; i++) {
      LocalDate weekStart = thisWeekStart.plusWeeks(i);
      LocalDate weekEnd = weekStart.plusDays(6);
      long count =
          rows.stream()
              .filter(r -> r.daysUntilDue >= 0)
              .filter(
                  r -> {
                    LocalDate next = parseDate(r.nextInspection);
                    return next != null && !next.isBefore(weekStart) && !next.isAfter(weekEnd);
                  })
              .count();
      String kind = weekEnd.isAfter(today.plusDays(30)) ? "later" : "soon";
      bars.add(new ComingDueBar(weekStart.format(WEEK_LABEL), count, kind));
    }
    return bars;
  }

  private OverdueAging buildOverdueAging(List<Row> rows) {
    long d1 = 0, d8 = 0, d31 = 0, d60 = 0;
    Set<String> checkedOutOverdue = new HashSet<>();
    for (Row row : rows) {
      if (row.daysUntilDue >= 0) {
        continue;
      }
      long overdueDays = Math.abs(row.daysUntilDue);
      if (overdueDays <= 7) {
        d1++;
      } else if (overdueDays <= 30) {
        d8++;
      } else if (overdueDays <= 60) {
        d31++;
      } else {
        d60++;
      }
      if ("Checked Out".equalsIgnoreCase(row.checkedState)) {
        checkedOutOverdue.add(row.assetMongoId);
      }
    }
    OverdueAging aging = new OverdueAging();
    aging.setRows(
        List.of(
            new AgingRow("1–7 days", d1, "#e8766a"),
            new AgingRow("8–30 days", d8, "#c5372c"),
            new AgingRow("31–60 days", d31, "#a32a21"),
            new AgingRow("60+ days", d60, "#7a1912")));
    aging.setCheckedOutCount(checkedOutOverdue.size());
    return aging;
  }

  private List<TemplateStat> buildTemplateStats(List<Row> rows) {
    Map<String, List<Row>> byTemplate =
        rows.stream().collect(Collectors.groupingBy(r -> r.template, LinkedHashMap::new, Collectors.toList()));
    List<TemplateStat> stats = new ArrayList<>();
    for (Map.Entry<String, List<Row>> entry : byTemplate.entrySet()) {
      List<Row> group = entry.getValue();
      TemplateStat stat = new TemplateStat();
      stat.setTemplate(entry.getKey());
      stat.setEveryDays(
          group.stream()
              .map(r -> r.everyDays)
              .filter(d -> d > 0)
              .findFirst()
              .orElse(0));
      Set<String> assetIds = group.stream().map(r -> r.assetMongoId).collect(Collectors.toSet());
      long overdue = group.stream().filter(r -> r.daysUntilDue < 0).count();
      long dueSoon = group.stream().filter(r -> r.daysUntilDue >= 0 && r.daysUntilDue <= DUE_SOON_DAYS).count();
      stat.setAssets(assetIds.size());
      stat.setOverdue(overdue);
      stat.setDueSoon(dueSoon);
      stat.setCompliance(
          group.isEmpty() ? 100.0 : round1(((double) (group.size() - overdue) / group.size()) * 100.0));
      stats.add(stat);
    }
    stats.sort(Comparator.comparingLong(TemplateStat::getOverdue).reversed());
    return stats;
  }

  private List<CustomerStat> buildTopCustomers(List<Row> rows) {
    Map<String, List<Row>> byCustomer = new HashMap<>();
    for (Row row : rows) {
      String key = row.customer == null || row.customer.isBlank() ? "No customer assigned" : row.customer;
      byCustomer.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
    }
    List<CustomerStat> stats = new ArrayList<>();
    for (Map.Entry<String, List<Row>> entry : byCustomer.entrySet()) {
      List<Row> group = entry.getValue();
      CustomerStat stat = new CustomerStat();
      stat.setCustomer(entry.getKey());
      Set<String> assetIds = group.stream().map(r -> r.assetMongoId).collect(Collectors.toSet());
      long overdue = group.stream().filter(r -> r.daysUntilDue < 0).count();
      long dueSoon = group.stream().filter(r -> r.daysUntilDue >= 0 && r.daysUntilDue <= DUE_SOON_DAYS).count();
      long oldest =
          group.stream()
              .filter(r -> r.daysUntilDue < 0)
              .mapToLong(r -> Math.abs(r.daysUntilDue))
              .max()
              .orElse(0);
      stat.setAssets(assetIds.size());
      stat.setOverdue(overdue);
      stat.setDueSoon(dueSoon);
      stat.setOldestOverdueDays(oldest);
      stats.add(stat);
    }
    stats.sort(Comparator.comparingLong(CustomerStat::getOverdue).reversed());
    return stats.stream().limit(10).collect(Collectors.toList());
  }

  private InspectionAssetRow toAssetRow(Row row) {
    InspectionAssetRow asset = new InspectionAssetRow();
    asset.setId(row.id);
    asset.setAssetName(row.assetName);
    asset.setCustomer(row.customer);
    asset.setTemplate(row.template);
    asset.setLastInspection(row.lastInspection);
    asset.setNextInspection(row.nextInspection);
    asset.setDaysUntilDue(row.daysUntilDue);
    asset.setStatus(row.status);
    asset.setCheckedState(row.checkedState);
    asset.setLastHandledBy(row.lastHandledBy);
    return asset;
  }

  private static String statusFor(long daysUntilDue) {
    if (daysUntilDue < 0) {
      return "Overdue";
    }
    if (daysUntilDue <= DUE_SOON_DAYS) {
      return "Due Soon";
    }
    return "Up to Date";
  }

  private static boolean matchesDaysMode(long daysUntilDue, String daysMode) {
    if (daysMode == null || "Any".equalsIgnoreCase(daysMode)) {
      return true;
    }
    return switch (daysMode) {
      case "Overdue" -> daysUntilDue < 0;
      case "Next 7 days" -> daysUntilDue >= 0 && daysUntilDue <= 7;
      case "8–30 days" -> daysUntilDue >= 8 && daysUntilDue <= 30;
      case "Over 30 days" -> daysUntilDue > 30;
      default -> true;
    };
  }

  private static int periodDays(String period) {
    if (period == null) {
      return 30;
    }
    return switch (period) {
      case "Next 7 days" -> 7;
      case "Next 90 days" -> 90;
      default -> 30;
    };
  }

  private static String resolveLastHandledBy(AssetCheckInOut checkInOut) {
    if (checkInOut == null) {
      return "";
    }
    List<AssetCheckInOutDetails> details = checkInOut.getDetailsList();
    if (details != null && !details.isEmpty()) {
      for (int i = details.size() - 1; i >= 0; i--) {
        AssetCheckInOutDetails detail = details.get(i);
        if (detail != null && hasText(detail.getEmployee())) {
          return detail.getEmployee();
        }
      }
    }
    if (hasText(checkInOut.getLastUpdatedBy())) {
      return checkInOut.getLastUpdatedBy();
    }
    return hasText(checkInOut.getCreatedBy()) ? checkInOut.getCreatedBy() : "";
  }

  private static LocalDate parseDate(String value) {
    if (!hasText(value)) {
      return null;
    }
    try {
      String date = value.length() >= 10 ? value.substring(0, 10) : value;
      return LocalDate.parse(date);
    } catch (Exception ex) {
      return null;
    }
  }

  private static String dateOnly(String value) {
    LocalDate date = parseDate(value);
    return date == null ? null : date.toString();
  }

  private static boolean hasText(String value) {
    return value != null && !value.isBlank();
  }

  private static boolean containsIgnoreCase(String value, String term) {
    return value != null && value.toLowerCase(Locale.ROOT).contains(term);
  }

  private static int percent(long part, long total) {
    return (int) Math.round((part * 100.0) / total);
  }

  private static double round1(double value) {
    return Math.round(value * 10.0) / 10.0;
  }

  private static class Row {
    private String assetMongoId;
    private Integer id;
    private String assetName;
    private String customer;
    private String category;
    private String location;
    private String template;
    private int everyDays;
    private String lastInspection;
    private String nextInspection;
    private long daysUntilDue;
    private String status;
    private String checkedState;
    private String lastHandledBy;
  }
}
