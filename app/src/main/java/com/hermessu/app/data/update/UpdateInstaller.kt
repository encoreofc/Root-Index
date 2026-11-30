package com.hermessu.app.data.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.File

/** Hands a verified APK to Android's PackageInstaller. The result comes back to [UpdateResultReceiver]. */
object UpdateInstaller {
    const val ACTION = "com.hermessu.app.UPDATE_RESULT"

    /** Writes [apk] into a new install session and commits it. Throws [UpdateException] when that fails. */
    fun commit(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller

        // A session left over from an earlier try would keep a stale confirmation around.
        for (old in installer.mySessions) {
            try {
                installer.abandonSession(old.sessionId)
            } catch (e: Exception) {
            }
        }

        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(apk.length())
        if (Build.VERSION.SDK_INT >= 31) {
            // Lets Android skip its "Update?" prompt when it is allowed to (see README, update section).
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }

        val id = try {
            installer.createSession(params)
        } catch (e: Exception) {
            throw UpdateException("Could not start the install: ${e.message ?: e.javaClass.simpleName}")
        }
        val session = installer.openSession(id)
        try {
            apk.inputStream().use { input ->
                session.openWrite("update.apk", 0, apk.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val intent = Intent(context, UpdateResultReceiver::class.java).setAction(ACTION)
            // The system fills in the status, so the PendingIntent has to be mutable (explicit intent: allowed on 14+).
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(context, id, intent, flags)
            session.commit(pending.intentSender)
        } catch (e: Exception) {
            try {
                session.abandon()
            } catch (e: Exception) {
            }
            throw UpdateException("Could not install: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            session.close()
        }
    }

    /** Throws away every install session this app has open. */
    fun abandonAll(context: Context) {
        val installer = context.packageManager.packageInstaller
        for (s in installer.mySessions) {
            try {
                installer.abandonSession(s.sessionId)
            } catch (e: Exception) {
            }
        }
    }
}

/** Receives the PackageInstaller's answer. After a successful install the app is killed, so success is usually seen on the next launch instead. */
class UpdateResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33)
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                Updater.onNeedsConfirmation(context.applicationContext, confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.onInstallSucceeded()
            else -> Updater.onInstallFailed(status, message)
        }
    }
}
