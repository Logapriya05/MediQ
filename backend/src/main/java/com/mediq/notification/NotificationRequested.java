package com.mediq.notification;

/** Published inside a business transaction; delivered only after that transaction commits. */
public record NotificationRequested(Long userId, String type, String message) {}
