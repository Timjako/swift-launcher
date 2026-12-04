package lu.swift.launcher

import android.service.notification.NotificationListenerService

/**
 * Service vide : sa seule raison d'être est de permettre, une fois l'accès aux notifications accordé,
 * de lire les sessions média actives (titre, pochette, lecture) via MediaSessionManager.
 */
class MediaListenerService : NotificationListenerService()
