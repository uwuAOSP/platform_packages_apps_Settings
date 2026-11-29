/*
 * SPDX-FileCopyrightText: The uwuAOSP Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.uwuaosp.appops

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.widget.Toast
import com.android.settings.R
import org.uwuaosp.appops.appjump.AppJumpSettingsActivity

/** Keeps existing entry points working while PermissionController owns permission details. */
class AppPolicyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val packageName = intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME)
        val feature = intent.getStringExtra(EXTRA_FEATURE)
        if (packageName.isNullOrBlank() || feature !in AppPolicyRepository.features) {
            Toast.makeText(this, R.string.app_policy_load_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val target = if (feature == "jump") {
            AppJumpSettingsActivity.createAppDetailIntent(this, packageName)
        } else {
            Intent(Intent.ACTION_MANAGE_APP_PERMISSION)
                .setPackage(packageManager.permissionControllerPackageName)
                .putExtra(Intent.EXTRA_PACKAGE_NAME, packageName)
                .putExtra(Intent.EXTRA_PERMISSION_GROUP_NAME, "uwu_control_$feature")
                .putExtra(Intent.EXTRA_USER, Process.myUserHandle())
        }
        try {
            startActivity(target)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.app_policy_load_failed, Toast.LENGTH_SHORT).show()
        } catch (e: SecurityException) {
            Toast.makeText(this, R.string.app_policy_load_failed, Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    companion object {
        const val EXTRA_FEATURE = "feature"

        fun createIntent(context: Context, packageName: String, feature: String): Intent =
            Intent(context, AppPolicyActivity::class.java)
                .putExtra(Intent.EXTRA_PACKAGE_NAME, packageName)
                .putExtra(EXTRA_FEATURE, feature)
    }
}
