package com.campus.smartparking.service;

import com.campus.smartparking.entity.AppNotification;
import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.repository.NotificationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class NotificationService {

    private final NotificationRepository notifications;

    public NotificationService(NotificationRepository notifications) {
        this.notifications = notifications;
    }

    @Transactional
    public void notify(AppUser user, String title, String message, String type) {
        AppNotification notification = new AppNotification();
        notification.setUser(user);
        notification.setTitle(title);
        notification.setMessage(message);
        notification.setType(type);
        notifications.save(notification);
    }

    public List<AppNotification> forUser(AppUser user) {
        return notifications.findByUserOrderByCreatedAtDesc(user);
    }

    @Transactional
    public void markAllRead(AppUser user) {
        List<AppNotification> unread = notifications.findByUserOrderByCreatedAtDesc(user).stream()
                .filter(n -> !n.isRead())
                .peek(n -> n.setRead(true))
                .toList();
        notifications.saveAll(unread);
    }
}
