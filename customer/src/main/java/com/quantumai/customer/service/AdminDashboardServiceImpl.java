package com.quantumai.customer.service;

import com.quantumai.customer.dto.AdminDashboardDTO;
import com.quantumai.customer.dto.AdminDashboardDTO.AdminCustomerRowDTO;
import com.quantumai.customer.dto.AdminDashboardDTO.AdminInvoiceRowDTO;
import com.quantumai.customer.dto.AdminDashboardDTO.AdminPlanRowDTO;
import com.quantumai.customer.dto.AdminDashboardDTO.AdminUserRowDTO;
import com.quantumai.customer.dto.AdminDashboardDTO.BillingSummaryDTO;
import com.quantumai.customer.dto.AdminDashboardDTO.ChartSeriesDTO;
import com.quantumai.customer.dto.MrrDTO;
import com.quantumai.customer.dto.SubscriptionGrowthDTO;
import com.quantumai.customer.entity.AuditLog;
import com.quantumai.customer.entity.CompanyInformation;
import com.quantumai.customer.entity.Customer;
import com.quantumai.customer.entity.Payment;
import com.quantumai.customer.entity.PaymentStatus;
import com.quantumai.customer.entity.Plans;
import com.quantumai.customer.entity.Subscription;
import com.quantumai.customer.entity.SubscriptionEnum;
import com.quantumai.customer.entity.SubscriptionPlan;
import com.quantumai.customer.entity.TrialStatus;
import com.quantumai.customer.entity.UserStatusEnum;
import com.quantumai.customer.entity.Users;
import com.quantumai.customer.entity.enums.InspectionInstanceStatus;
import com.quantumai.customer.repository.AssetCategoryInspectionInstanceRepository;
import com.quantumai.customer.repository.AssetsRepository;
import com.quantumai.customer.repository.AuditLogRepository;
import com.quantumai.customer.repository.CompanyInformationRepository;
import com.quantumai.customer.repository.CustomerRepository;
import com.quantumai.customer.repository.PaymentRepository;
import com.quantumai.customer.repository.PlansRepository;
import com.quantumai.customer.repository.SubscriptionRepository;
import com.quantumai.customer.repository.TrialStatusRepository;
import com.quantumai.customer.repository.UsersRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AdminDashboardServiceImpl implements AdminDashboardService {

  private final CompanyInformationRepository companyInformationRepository;
  private final CustomerRepository customerRepository;
  private final UsersRepository usersRepository;
  private final SubscriptionRepository subscriptionRepository;
  private final PlansRepository plansRepository;
  private final PaymentRepository paymentRepository;
  private final AssetsRepository assetsRepository;
  private final AssetCategoryInspectionInstanceRepository inspectionRepository;
  private final AuditLogRepository auditLogRepository;
  private final TrialStatusRepository trialStatusRepository;
  private final SubscriptionService subscriptionService;

  private static final DateTimeFormatter INVOICE_DATE = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);
  private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH);

  @Override
  public AdminDashboardDTO getDashboard() {
    List<CompanyInformation> companies = companyInformationRepository.findAll();
    Map<String, Plans> plansByName = plansRepository.findAll().stream()
        .filter(p -> p.getName() != null)
        .collect(Collectors.toMap(p -> p.getName().toLowerCase(Locale.ROOT), p -> p, (a, b) -> a));

    List<AdminCustomerRowDTO> customerRows = new ArrayList<>();
    Map<String, Double> mrrByCountry = new HashMap<>();
    Map<String, Long> planCounts = new HashMap<>();
    double totalMrr = 0;
    long totalAssets = 0;
    long totalInspections = 0;
    long totalCompletedInspections = 0;
    long totalSeats = 0;
    long assignedUsers = 0;

    for (CompanyInformation company : companies) {
      if (company.getId() == null) continue;
      Long companyId = company.getId();

      Customer owner = resolveOwner(companyId, company.getCustomerEmail());
      Subscription sub = resolveActiveSubscription(companyId);
      Plans plan = resolvePlan(sub, plansByName);

      long userCount = usersRepository.countByCompanyId(companyId);
      long seats = sub != null && sub.getPerson() != null ? sub.getPerson() : userCount;
      long assets = assetsRepository.countByCompanyId(companyId);
      long inspections = inspectionRepository.countByCompanyId(companyId);
      long completed = inspectionRepository.countByCompanyIdAndStatus(companyId, InspectionInstanceStatus.COMPLETED);
      double mrr = computeMrr(sub, plan);
      String planName = plan != null ? plan.getName() : (sub != null && sub.getPlan() != null ? sub.getPlan() : "—");
      String billing = resolveBillingStatus(companyId);
      String status = resolveAccountStatus(companyId, sub);

      customerRows.add(AdminCustomerRowDTO.builder()
          .id(companyId)
          .name(nullTo(company.getCompanyName(), "Company " + companyId))
          .contact(owner != null ? joinName(owner.getFirstName(), owner.getLastName()) : "—")
          .email(owner != null ? nullTo(owner.getEmail(), company.getCustomerEmail()) : nullTo(company.getCustomerEmail(), "—"))
          .country(nullTo(company.getCountry(), "—"))
          .state(nullTo(company.getState(), "—"))
          .plan(planName)
          .model("Per-User")
          .users(userCount)
          .seats(Math.max(seats, userCount))
          .assets(assets)
          .inspections(inspections)
          .mrr(round(mrr))
          .billing(billing)
          .status(status)
          .build());

      totalMrr += mrr;
      totalAssets += assets;
      totalInspections += inspections;
      totalCompletedInspections += completed;
      totalSeats += Math.max(seats, userCount);
      assignedUsers += userCount;
      mrrByCountry.merge(nullTo(company.getCountry(), "Unknown"), mrr, Double::sum);
      planCounts.merge(planName, 1L, Long::sum);
    }

    customerRows.sort(Comparator.comparing(AdminCustomerRowDTO::getName, String.CASE_INSENSITIVE_ORDER));

    long activeUsers = usersRepository.countByStatus(UserStatusEnum.active);
    long inactiveUsers = usersRepository.countByStatus(UserStatusEnum.inActive);
    List<AdminUserRowDTO> userRows = buildUsers(companies);
    List<AdminPlanRowDTO> planRows = buildPlans();
    List<AdminInvoiceRowDTO> invoices = buildInvoices(companies);
    List<List<String>> audit = buildAudit();
    BillingSummaryDTO billing = buildBilling(invoices);

    ChartSeriesDTO monthly = buildMonthlyRevenue();
    ChartSeriesDTO growth = buildCustomerGrowth(companies);
    ChartSeriesDTO planDistribution = toSeries(planCounts);
    ChartSeriesDTO revenueByCountry = toSeriesDouble(mrrByCountry);
    ChartSeriesDTO usage = buildUsageTrend();

    double utilization = totalSeats == 0 ? 0 : (assignedUsers * 100.0 / totalSeats);
    double completionPct = totalInspections == 0 ? 0 : (totalCompletedInspections * 100.0 / totalInspections);
    double collectedYtd = paymentRepository.findAll().stream()
        .filter(p -> p.getPaymentStatus() == PaymentStatus.PAID)
        .filter(p -> p.getTransactionDate() != null && p.getTransactionDate().getYear() == LocalDate.now().getYear())
        .mapToDouble(p -> p.getAmount() == null ? 0 : p.getAmount())
        .sum();

    List<List<String>> kpis = List.of(
        List.of("Total customers", String.valueOf(customerRows.size()), "Live"),
        List.of("Active / inactive users", formatCount(activeUsers) + " / " + formatCount(inactiveUsers), "Live"),
        List.of("Seats subscribed · utilization",
            formatCount(totalSeats) + " · " + String.format(Locale.US, "%.1f%%", utilization), "Live"),
        List.of("Assets managed", formatCount(totalAssets), "Live"),
        List.of("Inspections created / completed",
            formatCount(totalInspections) + " / " + formatCount(totalCompletedInspections),
            String.format(Locale.US, "%.1f%%", completionPct)),
        List.of("MRR", "$" + formatMoney(totalMrr), "Live"),
        List.of("Revenue collected", "$" + formatMoney(collectedYtd), "YTD"),
        List.of("Failed payments · outstanding",
            billing.getFailedCount() + " · $" + formatMoney(billing.getOutstanding()),
            billing.getFailedCount() > 0 ? "Needs attention" : "All clear")
    );

    return AdminDashboardDTO.builder()
        .kpis(kpis)
        .customers(customerRows)
        .users(userRows)
        .plans(planRows)
        .invoices(invoices)
        .audit(audit)
        .monthly(monthly)
        .growth(growth)
        .planDistribution(planDistribution)
        .revenueByCountry(revenueByCountry)
        .usage(usage)
        .billing(billing)
        .activeUsers(activeUsers)
        .inactiveUsers(inactiveUsers)
        .build();
  }

  private List<AdminUserRowDTO> buildUsers(List<CompanyInformation> companies) {
    Map<Long, String> companyNames = companies.stream()
        .filter(c -> c.getId() != null)
        .collect(Collectors.toMap(CompanyInformation::getId,
            c -> nullTo(c.getCompanyName(), "Company " + c.getId()), (a, b) -> a));

    return usersRepository.findAll().stream()
        .sorted(Comparator.comparing(u -> nullTo(u.getFirstName(), ""), String.CASE_INSENSITIVE_ORDER))
        .map(u -> AdminUserRowDTO.builder()
            .id(u.getId())
            .name(joinName(u.getFirstName(), u.getLastName()))
            .email(nullTo(u.getEmail(), "—"))
            .company(companyNames.getOrDefault(u.getCompanyId(), "—"))
            .role(u.getRole() != null ? nullTo(u.getRole().getName(), "—") : "—")
            .status(mapUserStatus(u.getStatus()))
            .lastActivity(formatLastActivity(u.getLastLogin()))
            .build())
        .collect(Collectors.toList());
  }

  private List<AdminPlanRowDTO> buildPlans() {
    return plansRepository.findAll().stream()
        .map(p -> AdminPlanRowDTO.builder()
            .id(p.getId())
            .name(nullTo(p.getName(), "Unnamed"))
            .model("Per-User")
            .perUser(p.getMonthly() == null ? 0 : p.getMonthly())
            .platformFee(0)
            .interval("Monthly")
            .status("Active")
            .description(nullTo(p.getDescription1(), ""))
            .features(joinFeatures(p))
            .build())
        .collect(Collectors.toList());
  }

  private List<AdminInvoiceRowDTO> buildInvoices(List<CompanyInformation> companies) {
    Map<Long, String> companyNames = companies.stream()
        .filter(c -> c.getId() != null)
        .collect(Collectors.toMap(CompanyInformation::getId,
            c -> nullTo(c.getCompanyName(), "Company " + c.getId()), (a, b) -> a));

    return paymentRepository.findAll().stream()
        .sorted(Comparator.comparing(Payment::getTransactionDate, Comparator.nullsLast(Comparator.reverseOrder())))
        .limit(50)
        .map(p -> AdminInvoiceRowDTO.builder()
            .no(firstNonBlank(p.getInvoiceId(), p.getPaymentId(), p.getId()))
            .customer(companyNames.getOrDefault(p.getCompanyId(), "—"))
            .amount(p.getAmount() == null ? 0 : p.getAmount())
            .date(p.getTransactionDate() == null ? "—" : INVOICE_DATE.format(p.getTransactionDate()))
            .status(mapPaymentStatus(p.getPaymentStatus()))
            .build())
        .collect(Collectors.toList());
  }

  private BillingSummaryDTO buildBilling(List<AdminInvoiceRowDTO> invoices) {
    List<Payment> failed = paymentRepository.findByPaymentStatus(PaymentStatus.FAILED);
    List<Payment> pending = paymentRepository.findByPaymentStatus(PaymentStatus.PENDING);
    double outstanding = pending.stream().mapToDouble(p -> p.getAmount() == null ? 0 : p.getAmount()).sum()
        + failed.stream().mapToDouble(p -> p.getAmount() == null ? 0 : p.getAmount()).sum();
    YearMonth thisMonth = YearMonth.now();
    double collected = paymentRepository.findAll().stream()
        .filter(p -> p.getPaymentStatus() == PaymentStatus.PAID)
        .filter(p -> p.getTransactionDate() != null
            && YearMonth.from(p.getTransactionDate()).equals(thisMonth))
        .mapToDouble(p -> p.getAmount() == null ? 0 : p.getAmount())
        .sum();
    return BillingSummaryDTO.builder()
        .outstanding(round(outstanding))
        .failedCount(failed.size())
        .collected(round(collected))
        .outstandingInvoices(pending.size() + failed.size())
        .build();
  }

  private List<List<String>> buildAudit() {
    return auditLogRepository
        .findAll(PageRequest.of(0, 25, Sort.by(Sort.Direction.DESC, "timestamp")))
        .getContent()
        .stream()
        .map(this::toAuditRow)
        .collect(Collectors.toList());
  }

  private List<String> toAuditRow(AuditLog log) {
    String action = log.getAction() == null ? "Action" : log.getAction().name();
    if (log.getModule() != null) {
      action = log.getModule().name() + " " + action;
    }
    String target = firstNonBlank(log.getEntityName(), log.getDescription(), log.getPerformedByEmail(), "—");
    return List.of(action, target);
  }

  private ChartSeriesDTO buildMonthlyRevenue() {
    LocalDate end = LocalDate.now();
    LocalDate start = end.minusMonths(11).withDayOfMonth(1);
    try {
      List<MrrDTO> trend = subscriptionService.getMrrTrend(start, end);
      if (trend != null && !trend.isEmpty()) {
        List<String> labels = new ArrayList<>();
        List<Double> values = new ArrayList<>();
        for (MrrDTO m : trend) {
          labels.add(m.getDate() == null ? "—" : MONTH_LABEL.format(m.getDate()));
          values.add(m.getMrrAmount() == null ? 0d : m.getMrrAmount().doubleValue());
        }
        return ChartSeriesDTO.builder().labels(labels).values(values).build();
      }
    } catch (Exception ignored) {
      // fall through to payment-based monthly series
    }

    Map<YearMonth, Double> byMonth = new HashMap<>();
    for (int i = 11; i >= 0; i--) {
      byMonth.put(YearMonth.now().minusMonths(i), 0d);
    }
    for (Payment p : paymentRepository.findAll()) {
      if (p.getPaymentStatus() != PaymentStatus.PAID || p.getTransactionDate() == null) continue;
      YearMonth ym = YearMonth.from(p.getTransactionDate());
      if (byMonth.containsKey(ym)) {
        byMonth.merge(ym, p.getAmount() == null ? 0d : p.getAmount(), Double::sum);
      }
    }
    List<String> labels = new ArrayList<>();
    List<Double> values = new ArrayList<>();
    byMonth.keySet().stream().sorted().forEach(ym -> {
      labels.add(MONTH_LABEL.format(ym.atDay(1)));
      values.add(round(byMonth.get(ym)));
    });
    return ChartSeriesDTO.builder().labels(labels).values(values).build();
  }

  private ChartSeriesDTO buildCustomerGrowth(List<CompanyInformation> companies) {
    LocalDate end = LocalDate.now();
    LocalDate start = end.minusMonths(6).withDayOfMonth(1);
    try {
      List<SubscriptionGrowthDTO> growth = subscriptionService.getSubscriptionGrowth(start, end);
      if (growth != null && !growth.isEmpty()) {
        List<String> labels = new ArrayList<>();
        List<Double> values = new ArrayList<>();
        long running = 0;
        for (SubscriptionGrowthDTO g : growth) {
          running += g.getNetGrowth();
          labels.add(g.getDate() == null ? "—" : MONTH_LABEL.format(g.getDate()));
          values.add((double) Math.max(running, 0));
        }
        if (!values.isEmpty()) {
          return ChartSeriesDTO.builder().labels(labels).values(values).build();
        }
      }
    } catch (Exception ignored) {
      // fall through
    }

    // Fallback: cumulative company count over last 7 months using customer createdAt is unavailable —
    // show current total flat series so charts still render.
    List<String> labels = new ArrayList<>();
    List<Double> values = new ArrayList<>();
    long total = companies.size();
    for (int i = 6; i >= 0; i--) {
      labels.add(MONTH_LABEL.format(LocalDate.now().minusMonths(i)));
      values.add((double) total);
    }
    return ChartSeriesDTO.builder().labels(labels).values(values).build();
  }

  private ChartSeriesDTO buildUsageTrend() {
    List<String> labels = new ArrayList<>();
    List<Double> values = new ArrayList<>();
    List<?> all;
    try {
      all = inspectionRepository.findAll();
    } catch (Exception e) {
      all = List.of();
    }
    for (int i = 6; i >= 0; i--) {
      LocalDate monthStart = LocalDate.now().minusMonths(i).withDayOfMonth(1);
      LocalDate monthEnd = monthStart.plusMonths(1);
      labels.add(MONTH_LABEL.format(monthStart));
      long count = all.stream()
          .map(o -> (com.quantumai.customer.entity.AssetCategoryInspectionInstance) o)
          .filter(inst -> inst.getUpdatedAt() != null)
          .filter(inst -> {
            LocalDate d = inst.getUpdatedAt().toLocalDate();
            return !d.isBefore(monthStart) && d.isBefore(monthEnd);
          })
          .count();
      values.add((double) count);
    }
    return ChartSeriesDTO.builder().labels(labels).values(values).build();
  }

  private ChartSeriesDTO toSeries(Map<String, Long> map) {
    List<String> labels = new ArrayList<>();
    List<Double> values = new ArrayList<>();
    map.entrySet().stream()
        .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
        .forEach(e -> {
          labels.add(e.getKey());
          values.add(e.getValue().doubleValue());
        });
    return ChartSeriesDTO.builder().labels(labels).values(values).build();
  }

  private ChartSeriesDTO toSeriesDouble(Map<String, Double> map) {
    List<String> labels = new ArrayList<>();
    List<Double> values = new ArrayList<>();
    map.entrySet().stream()
        .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
        .forEach(e -> {
          labels.add(e.getKey());
          values.add(round(e.getValue()));
        });
    return ChartSeriesDTO.builder().labels(labels).values(values).build();
  }

  private Customer resolveOwner(Long companyId, String companyEmail) {
    if (companyEmail != null) {
      Optional<Customer> byEmail = customerRepository.findByEmailAndCompanyId(companyEmail, companyId);
      if (byEmail.isPresent()) return byEmail.get();
    }
    List<Customer> list = customerRepository.findByCompanyId(companyId);
    return list.stream()
        .filter(c -> c.getRole() != null && c.getRole().toUpperCase(Locale.ROOT).contains("ADMIN"))
        .findFirst()
        .orElse(list.isEmpty() ? null : list.get(0));
  }

  private Subscription resolveActiveSubscription(Long companyId) {
    return subscriptionRepository
        .findByCompanyIdAndStatus(companyId, SubscriptionEnum.ACTIVE)
        .orElseGet(() -> subscriptionRepository.findByCompanyId(companyId).stream()
            .max(Comparator.comparing(Subscription::getSubscriptionDate, Comparator.nullsLast(Comparator.naturalOrder())))
            .orElse(null));
  }

  private Plans resolvePlan(Subscription sub, Map<String, Plans> plansByName) {
    if (sub == null || sub.getPlan() == null) return null;
    return plansByName.get(sub.getPlan().toLowerCase(Locale.ROOT));
  }

  private double computeMrr(Subscription sub, Plans plan) {
    if (sub == null) return 0;
    if (sub.getAmount() != null && sub.getAmount() > 0) {
      if (sub.getSubscriptionPlan() == SubscriptionPlan.ANNUAL) {
        return sub.getAmount() / 12.0;
      }
      return sub.getAmount();
    }
    if (plan != null && plan.getMonthly() != null && sub.getPerson() != null) {
      return plan.getMonthly() * sub.getPerson();
    }
    return 0;
  }

  private String resolveBillingStatus(Long companyId) {
    List<Payment> payments = paymentRepository.findByCompanyId(companyId);
    if (payments.isEmpty()) return "Paid";
    Payment latest = payments.stream()
        .max(Comparator.comparing(Payment::getTransactionDate, Comparator.nullsLast(Comparator.naturalOrder())))
        .orElse(null);
    return latest == null ? "Paid" : mapPaymentStatus(latest.getPaymentStatus());
  }

  private String resolveAccountStatus(Long companyId, Subscription sub) {
    Optional<TrialStatus> trial = trialStatusRepository.findByCompanyId(companyId);
    if (trial.isPresent() && trial.get().isTrialActive()) return "Trial";
    if (sub == null) return trial.isPresent() && trial.get().isTrialExpired() ? "Closed" : "Active";
    return switch (sub.getStatus()) {
      case ACTIVE -> "Active";
      case FAILED -> "Suspended";
      case EXPIRED -> "Closed";
      case PENDING, UPCOMING -> "Trial";
    };
  }

  private String mapPaymentStatus(PaymentStatus status) {
    if (status == null) return "Draft";
    return switch (status) {
      case PAID -> "Paid";
      case FAILED -> "Failed";
      case PENDING -> "Past Due";
      case CANCELLED -> "Draft";
    };
  }

  private String mapUserStatus(UserStatusEnum status) {
    if (status == null) return "Inactive";
    return switch (status) {
      case active -> "Active";
      case inActive, invited -> "Inactive";
    };
  }

  private String formatLastActivity(LocalDateTime lastLogin) {
    if (lastLogin == null) return "—";
    long hours = ChronoUnit.HOURS.between(lastLogin, LocalDateTime.now());
    if (hours < 1) return "Just now";
    if (hours < 24) return hours + "h ago";
    long days = ChronoUnit.DAYS.between(lastLogin, LocalDateTime.now());
    return days + " days ago";
  }

  private String joinName(String first, String last) {
    String name = ((first == null ? "" : first) + " " + (last == null ? "" : last)).trim();
    return name.isEmpty() ? "—" : name;
  }

  private String joinFeatures(Plans p) {
    return List.of(p.getDescription2(), p.getDescription3(), p.getDescription4(), p.getDescription5()).stream()
        .filter(Objects::nonNull)
        .filter(s -> !s.isBlank())
        .collect(Collectors.joining(", "));
  }

  private String nullTo(String value, String fallback) {
    return value == null || value.isBlank() ? fallback : value;
  }

  private String firstNonBlank(String... values) {
    for (String v : values) {
      if (v != null && !v.isBlank()) return v;
    }
    return "—";
  }

  private double round(double v) {
    return Math.round(v * 100.0) / 100.0;
  }

  private String formatCount(long n) {
    return String.format(Locale.US, "%,d", n);
  }

  private String formatMoney(double n) {
    return String.format(Locale.US, "%,.0f", n);
  }
}
