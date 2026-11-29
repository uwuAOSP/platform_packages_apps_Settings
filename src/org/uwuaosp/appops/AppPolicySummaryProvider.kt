/*
 * SPDX-FileCopyrightText: The uwuAOSP Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.uwuaosp.appops

import android.Manifest
import android.app.UwuAppPolicyManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import org.uwuaosp.appops.clipboard.ClipboardPolicySecureSettings
import org.uwuaosp.appops.sensors.SensorPolicySecureSettings

class AppPolicySummaryProvider : ContentProvider() {
    private val uri = Uri.parse("content://${AppPolicyRepository.AUTHORITY}")

    override fun onCreate(): Boolean {
        val ctx = context ?: return false
        val handler = Handler(Looper.getMainLooper())
        UwuAppPolicyManager.watch(ctx, handler) { user ->
            if (user == UserHandle.myUserId()) ctx.contentResolver.notifyChange(uri, null)
        }
        val observer =
            object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    ctx.contentResolver.notifyChange(uri, null)
                }
            }
        for (key in
            arrayOf(
                Settings.Secure.UWU_APP_CLIPBOARD_PROMPTS_ENABLED,
                Settings.Secure.DEFAULT_INPUT_METHOD,
            )) {
            ctx.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(key),
                false,
                observer,
            )
        }
        return true
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = enforceReader()
        require(arg != null)
        val identity = Binder.clearCallingIdentity()
        try {
            return when (method) {
                "get_app_policy_summary" -> AppPolicyRepository.summaries(ctx, arg)
                "get_app_policy_detail" -> {
                    val app = AppPolicyRepository.requireApp(ctx, arg)
                    val state = AppPolicyRepository.snapshot()
                    Bundle().apply {
                        putBoolean("editable", AppPolicyRepository.clipboardEditable(ctx, app))
                        putBoolean("prompts_enabled", ClipboardPolicySecureSettings.isPromptEnabled(ctx))
                        putInt("read", AppPolicyRepository.clipboardPolicy(
                            ctx, app, state, UwuAppPolicyManager.CLIPBOARD_READ))
                        putInt("write", AppPolicyRepository.clipboardPolicy(
                            ctx, app, state, UwuAppPolicyManager.CLIPBOARD_WRITE))
                        putInt("sensor", UwuAppPolicyManager.policy(
                            state, arg, UwuAppPolicyManager.SENSOR))
                    }
                }
                "set_app_policy" -> {
                    val app = AppPolicyRepository.requireApp(ctx, arg)
                    val input = requireNotNull(extras)
                    val policy = input.getInt("policy", -1)
                    require(policy in 0..2)
                    val saved = when (input.getString("operation")) {
                        "read", "write" -> {
                            check(AppPolicyRepository.clipboardEditable(ctx, app))
                            val operation = if (input.getString("operation") == "read")
                                ClipboardPolicySecureSettings.OPERATION_READ
                            else ClipboardPolicySecureSettings.OPERATION_WRITE
                            ClipboardPolicySecureSettings.setPolicy(ctx, arg, operation, policy)
                        }
                        "sensor" -> SensorPolicySecureSettings.setPolicy(ctx, arg, policy)
                        else -> error("Unknown app policy operation")
                    }
                    Bundle().apply { putBoolean("saved", saved) }
                }
                else -> error("Unknown app policy method")
            }
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    private fun enforceReader(): Context {
        val ctx = requireNotNull(context)
        ctx.enforceCallingOrSelfPermission(
            Manifest.permission.MANAGE_APP_OPS_MODES,
            "Read app policy summaries",
        )
        if (UserHandle.getUserId(Binder.getCallingUid()) != UserHandle.myUserId()) {
            ctx.enforceCallingOrSelfPermission(
                Manifest.permission.INTERACT_ACROSS_USERS_FULL,
                "Read another user's app policies",
            )
        }
        return ctx
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor = query(uri, projection, selection, selectionArgs, sortOrder, null)

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
        cancellationSignal: CancellationSignal?,
    ): Cursor {
        val ctx = enforceReader()
        val path = uri.pathSegments
        require(
            uri.authority == AppPolicyRepository.AUTHORITY &&
                path.size == 2 &&
                path[0] == "apps" &&
                path[1] in AppPolicyRepository.features
        )
        require(
            projection == null && selection == null && selectionArgs == null && sortOrder == null
        )
        val identity = Binder.clearCallingIdentity()
        try {
            return AppPolicyRepository.queryApps(ctx, path[1], cancellationSignal).apply {
                setNotificationUri(ctx.contentResolver, this@AppPolicySummaryProvider.uri)
            }
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = error("Read-only provider")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        error("Read-only provider")

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = error("Read-only provider")
}
