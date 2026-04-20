package com.schoolms.mobile.firebase

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.schoolms.mobile.data.SchoolRepository
import com.schoolms.mobile.data.SessionManager
import com.schoolms.mobile.ui.NotificationHelper

class SchoolMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        MessagingTopics.refreshUserTopics(SessionManager.currentUser)
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val dataTitle = remoteMessage.data["title"].orEmpty()
        val dataBody = remoteMessage.data["message"].orEmpty()
        val title = dataTitle.ifBlank { remoteMessage.notification?.title.orEmpty() }
        val body = dataBody.ifBlank { remoteMessage.notification?.body.orEmpty() }
        val eventType = remoteMessage.data["event_type"].orEmpty().trim()
        val targetUsername = remoteMessage.data["target"].orEmpty().trim().lowercase()
        val className = remoteMessage.data["class_name"].orEmpty().trim()
        val role = remoteMessage.data["role"].orEmpty().trim().lowercase()
        val currentUser = SessionManager.currentUser
        val notifiableTypes = setOf(
            "announcement_publish",
            "announcement_update",
            "events",
            "attendance",
            "homework_publish",
            "homework_submission",
            "marks",
            "feedback",
            "feedback_reply",
            "admission",
            "admission_reply"
        )
        val hasAudience = targetUsername.isNotBlank() || role.isNotBlank() || className.isNotBlank()

        val userClasses = buildSet {
            currentUser?.className?.takeIf { it.isNotBlank() }?.let(::add)
            currentUser?.classNames?.filter { it.isNotBlank() }?.forEach(::add)
        }

        val canShow = currentUser != null &&
            eventType in notifiableTypes &&
            hasAudience &&
            (targetUsername.isBlank() || currentUser.username.trim().lowercase() == targetUsername) &&
            (role.isBlank() || currentUser.role.name.lowercase() == role) &&
            (className.isBlank() || userClasses.contains(className))

        if (canShow && title.isNotBlank() && body.isNotBlank()) {
            NotificationHelper.showRealtimeUpdate(this, title, body)
        }
        SchoolRepository.refreshSharedStateOnce { }
    }
}
