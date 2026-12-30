package com.quantumai.customer.config;

import com.quantumai.customer.entity.*;
import com.quantumai.customer.repository.CompanyInformationRepository;
import com.quantumai.customer.repository.SubscriptionRepository;
import com.quantumai.customer.repository.TrialStatusRepository;
import com.quantumai.customer.repository.UsersRepository;
import com.quantumai.customer.service.EmailService;
import com.quantumai.customer.service.NotificationService;
import com.quantumai.customer.service.PurgeService;
import com.quantumai.customer.service.SubscriptionService;
import com.quantumai.customer.entity.StatusEnum;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.chrono.ChronoLocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Scheduled subscription and purge tasks kept out of {@code CustomerApplication}
 * to avoid DevTools restart race conditions where the main class is wired
 * before dependent beans (e.g. SubscriptionService) are fully registered.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SubscriptionScheduledTasks {

    private final SubscriptionService subscriptionService;
    private final UsersRepository usersRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final NotificationService notificationService;
    private final PurgeService purgeService;
    private final TrialStatusRepository trialStatusRepository;
    private final EmailService emailService;
    private final CompanyInformationRepository companyInformationRepository;

    @Value("${purge.expiry.days}")
    private int purgeExpiryDays;

    @Scheduled(cron = "0 0 0 * * ?")
// @Scheduled(cron = "0 * * * * ?")
    public void updateAllSubscriptionExpiry() {
        log.info("updateAllSubscriptionExpiryTriggered->{}", LocalDateTime.now());
        subscriptionService.isExpired();
        List<Subscription> subscriptionList = subscriptionRepository.findByStatus(SubscriptionEnum.ACTIVE);
        subscriptionList.forEach((data) -> {
            long activeUserCount = usersRepository.countByCompanyIdAndStatus(data.getCompanyId(), com.quantumai.customer.entity.StatusEnum.active);
            if (activeUserCount > data.getPerson()) {
                log.info("Notification Sent For Inactivate user or upgrade subscription to avoid account lock for company Id {}", data.getCompanyId());
                Notification notification = new Notification("", "ALERT!!",
                        "Alert!! Please Inactivate user or upgrade subscription to avoid account lock",
                        NotificationType.COMPANY, "", data.getCompanyId(), LocalDateTime.now(), null);
                notificationService.sendNotificationToAdmin(data.getCompanyId(), notification);
            }
        });

        log.info("Purge Service Called");
        purgeService.purgeOldData();
        checkForInactiveUserForNextSubscription();
        expirySendNotification();
        notifyUpcomingSubscriptionUserReduction();
    }
    private void checkForInactiveUserForNextSubscription(){
//        List<Long> companyIds=companyInformationRepository.findAll().stream().map(CompanyInformation::getId).toList();
        List<Subscription> upcomingSubscriptionList = subscriptionRepository.findByStatus(SubscriptionEnum.UPCOMING);
        List<Long> companyIds = upcomingSubscriptionList.stream().map(Subscription::getCompanyId).toList();
        List<Subscription> activeSubscriptionList = subscriptionRepository.findByCompanyIdInAndStatus(companyIds,SubscriptionEnum.ACTIVE);
        Map<Long,Long> companyIdToActiveUserCountMap = new HashMap<>();
        activeSubscriptionList.forEach((data) -> {
            long activeUserCount = usersRepository.countByCompanyIdAndStatus(data.getCompanyId(), com.quantumai.customer.entity.StatusEnum.active);
            companyIdToActiveUserCountMap.put(data.getCompanyId(),activeUserCount);
        });
        upcomingSubscriptionList.forEach((data) -> {
            long activeUserCount = companyIdToActiveUserCountMap.getOrDefault(data.getCompanyId(), 1L);
            long userCount = activeUserCount - data.getPerson();
            if (activeUserCount > data.getPerson()&&data.getSubscriptionDate().isBefore(ChronoLocalDate.from(LocalDateTime.now().plusDays(7)))&&data.getSubscriptionDate().isAfter(ChronoLocalDate.from(LocalDateTime.now()))) {
                log.info("Notification Sent For Inactivate user or upgrade subscription to avoid account lock for company Id {}", data.getCompanyId());
                Notification notification = new Notification("", "ALERT!!",
                        "Alert!! Your account has " + userCount
                                + " extra active user(s) beyond the limit of your upcoming subscription plan. "
                                + "Please inactivate the extra active users or upgrade your subscription to avoid account lock and ensure uninterrupted access to AssetYug.",
                        NotificationType.COMPANY, "", data.getCompanyId(), LocalDateTime.now(), null);
                notificationService.sendNotificationToAdmin(data.getCompanyId(), notification);
                emailToAdminForInactivateUserForNextSubscription(data.getCompanyId(),activeUserCount-data.getPerson());
            }
        });
    }
    private void emailToAdminForInactivateUserForNextSubscription(Long companyId,Long userCount) {
        List<Users> userList = usersRepository.findByCompanyId(companyId);
        userList = userList.stream().filter((user) -> user.getRole().getName().equals("ADMIN")).toList();
        userList.forEach((user) -> emailService.sendEmail(
                user.getEmail(),
                "AssetYug - Action Required: Deactivate Inactive Users",
                 "Your account currently has " + userCount
                        + " extra active user(s) beyond the allowed limit for your upcoming subscription plan. Please review the users associated with your AssetYug account and deactivate any users who are no longer active or do not require access.\n"
                        + "\n"
                        + "Please ensure that the number of active users is within the limit allowed by your upcoming subscription plan. If your account does not meet the subscription requirements, you may be unable to access or use the application until the necessary changes are made.\n"
                        + "\n"
                        + "Required Action:\n"
                        + "1. Review the users registered under your account.\n"
                        + "2. Deactivate users who no longer require access.\n"
                        + "3. Ensure your account complies with your upcoming subscription's user limit.\n"
                        + "\n"
                        + "Please complete these changes as soon as possible to avoid any interruption to your AssetYug services.\n"
                        + "\n"
                        + "If you have any questions or need assistance, please feel free to contact our support team.\n"
                        + "\n"
                        + "Thank you for choosing AssetYug.\n",
                user.getFirstName()
        ));
    }
    private void expirySendNotification() {
        log.info("Notification Sent For Inactivate user or upgrade subscription to avoid account lock for company Id ");
        trialStatusRepository.findByTrialEndDateBetween(LocalDateTime.now().minusDays(purgeExpiryDays), LocalDateTime.now())
                .forEach(trialStatus -> {
                    Optional<Subscription> data = subscriptionRepository.findByCompanyIdAndStatus(
                            trialStatus.getCompanyId(), SubscriptionEnum.ACTIVE);
                    if (data.isEmpty()) {
                        Long companyId = trialStatus.getCompanyId();
                        log.info("Trial Expiry Notification Sent For Company Id {}", companyId);
                        Notification notification = new Notification("", "ALERT!!",
                                "Alert!! Your Trial Has Ended\n" +
                                        "We'll keep your data for the next " + purgeExpiryDays + " days.\n" +
                                        "Upgrade now to continue accessing your account.",
                                NotificationType.COMPANY, "", companyId, LocalDateTime.now(), null);
                        notificationService.sendNotificationToAdmin(companyId, notification);
                        emailToAdmin(companyId);
                    }
                });
    }

    private void emailToAdmin(Long companyId) {
        List<Users> userList = usersRepository.findByCompanyId(companyId);
        userList = userList.stream().filter((user) -> user.getRole().getName().equals("ADMIN")).toList();
        userList.forEach((user) -> emailService.sendEmail(user.getEmail(), "AssetYug - Trial Ended",
                "The trial period for your account has ended. Please note that we will retain your data for the next "
                        + purgeExpiryDays + " days. During this time, you may choose to upgrade your plan to continue accessing your data and services without interruption.\n"
                        + "\n"
                        + "If no action is taken within 3 days, the data associated with your trial account may be permanently deleted.\n"
                        + "\n"
                        + "If you have any questions or need assistance, feel free to reach out.",
                user.getFirstName()));
    }
    private void notifyUpcomingSubscriptionUserReduction() {
        LocalDate notificationDate = LocalDate.now().plusDays(7);

        subscriptionRepository.findByStatus(SubscriptionEnum.UPCOMING).stream()
                .filter(subscription -> subscription.getSubscriptionDate() != null
                        && subscription.getSubscriptionDate().equals(notificationDate)
                        && subscription.getCompanyId() != null
                        && subscription.getPerson() != null)
                .forEach(subscription -> {
                    long activeUserCount = usersRepository.countByCompanyIdAndStatus(
                            subscription.getCompanyId(), StatusEnum.active);

                    if (activeUserCount <= subscription.getPerson()) {
                        return;
                    }

                    long usersToDeactivate = activeUserCount - subscription.getPerson();
                    String message = "Your upcoming subscription starts on "
                            + subscription.getSubscriptionDate() + " and includes "
                            + subscription.getPerson() + " user seats, but "
                            + activeUserCount + " users are currently active. Please deactivate at least "
                            + usersToDeactivate
                            + " user(s) before it starts to avoid losing access, or update your subscription.";

                    Notification notification = new Notification(
                            "", "Upcoming subscription user limit", message,
                            NotificationType.COMPANY, "", subscription.getCompanyId(),
                            LocalDateTime.now(), null);

                    notificationService.sendNotificationToAdmin(
                            subscription.getCompanyId(), notification);
                    emailAdmins(subscription, message);
                });
    }

    private void emailAdmins(Subscription subscription, String message) {
        List<Users> admins = usersRepository.findByCompanyId(subscription.getCompanyId()).stream()
                .filter(user -> user.getRole() != null
                        && "ADMIN".equals(user.getRole().getName()))
                .toList();

        admins.forEach(admin -> emailService.sendEmail(
                admin.getEmail(),
                "AssetYug - Upcoming subscription user limit",
                message,
                admin.getFirstName()));
    }
}
