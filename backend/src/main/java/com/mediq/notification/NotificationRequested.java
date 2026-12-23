package com.mediq.notification;

/** Published inside a business transaction, which also stores it for delivery (NotificationService). */
public record NotificationRequested(Long userId, String type, String message) {}
