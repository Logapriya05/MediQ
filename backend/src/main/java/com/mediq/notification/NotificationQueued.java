package com.mediq.notification;

/** The message is stored and can be delivered as soon as the surrounding transaction commits. */
record NotificationQueued(Long deliveryId) {}
