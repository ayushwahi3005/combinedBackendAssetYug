package com.quantumai.customer.repository;

import com.quantumai.customer.entity.UserNotification;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

public class UserNotificationRepositoryImpl {

    @Autowired
    MongoTemplate mongoTemplate;

    public List<UserNotification> findRecentNotificationsWithDetails(String email){
        Query query=new Query();
//        query.addCriteria(Criteria.where("isRead").is(false).and("deliveredAt").gte(LocalDateTime.now().minusMonths(1)).and("userId").is(email));
        query.addCriteria(Criteria.where("userId").is(email)
                .orOperator(
                        new Criteria().andOperator(
                                Criteria.where("isRead").is(false),
                                Criteria.where("deliveredAt").gte(LocalDateTime.now().minusMonths(1))
                        ),
                        new Criteria().andOperator(
                                Criteria.where("isRead").is(true),
                                Criteria.where("deliveredAt").gte(LocalDateTime.now().minusWeeks(1))
                        )));
        List<UserNotification> notificationList=mongoTemplate.find(query, UserNotification.class);
        return notificationList;
    }

    /**
     * ✅ Fetch notifications with pagination support (lazy loading)
     * @param email - User email ID
     * @param pageNumber - Page number (0-based)
     * @param pageSize - Number of notifications per page (default 10)
     * @return List of notifications for the given page
     */
    public List<UserNotification> findPaginatedNotifications(String email, int pageNumber, int pageSize) {
        Query query = new Query();
        query.addCriteria(Criteria.where("userId").is(email)
                .orOperator(
                        new Criteria().andOperator(
                                Criteria.where("isRead").is(false),
                                Criteria.where("deliveredAt").gte(LocalDateTime.now().minusMonths(1))
                        ),
                        new Criteria().andOperator(
                                Criteria.where("isRead").is(true),
                                Criteria.where("deliveredAt").gte(LocalDateTime.now().minusWeeks(1))
                        )));

        // ✅ Sort by deliveredAt in descending order (newest first)
        query.with(org.springframework.data.domain.Sort.by(
                org.springframework.data.domain.Sort.Direction.DESC, "deliveredAt"));

        // ✅ Skip and limit for pagination
        int skip = pageNumber * pageSize;
        query.skip(skip).limit(pageSize);

        List<UserNotification> notifications = mongoTemplate.find(query, UserNotification.class);
        notifications.forEach(n -> n.setTimeAgo(formatTimeAgo(n.getDeliveredAt())));
        return notifications;
    }

    private static String formatTimeAgo(LocalDateTime deliveredAt) {
        if (deliveredAt == null) {
            return null;
        }
        long minutes = ChronoUnit.MINUTES.between(deliveredAt, LocalDateTime.now());
        if (minutes < 1) {
            return "Just now";
        }
        if (minutes < 60) {
            return minutes + (minutes == 1 ? " minute ago" : " minutes ago");
        }
        long hours = ChronoUnit.HOURS.between(deliveredAt, LocalDateTime.now());
        if (hours < 24) {
            return hours + (hours == 1 ? " hour ago" : " hours ago");
        }
        long days = ChronoUnit.DAYS.between(deliveredAt, LocalDateTime.now());
        if (days < 7) {
            return days + (days == 1 ? " day ago" : " days ago");
        }
        long weeks = days / 7;
        if (weeks < 5) {
            return weeks + (weeks == 1 ? " week ago" : " weeks ago");
        }
        long months = days / 30;
        if (months < 12) {
            return months + (months == 1 ? " month ago" : " months ago");
        }
        long years = days / 365;
        return years + (years == 1 ? " year ago" : " years ago");
    }

    /**
     * ✅ Get total count of notifications for a user
     * @param email - User email ID
     * @return Total count of notifications
     */
    public long countUserNotifications(String email) {
        Query query = new Query();
        query.addCriteria(Criteria.where("userId").is(email)
                .orOperator(
                        new Criteria().andOperator(
                                Criteria.where("isRead").is(false),
                                Criteria.where("deliveredAt").gte(LocalDateTime.now().minusMonths(1))
                        ),
                        new Criteria().andOperator(
                                Criteria.where("isRead").is(true),
                                Criteria.where("deliveredAt").gte(LocalDateTime.now().minusWeeks(1))
                        )));

        return mongoTemplate.count(query, UserNotification.class);
    }
}



