/*
 * SPDX-FileCopyrightText: The uwuAOSP Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.uwuaosp.appops.sensors;

import android.app.UwUAppPolicyManager;
import android.content.Context;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.ArrayMap;

public final class SensorPolicySecureSettings {
    public static final int POLICY_ALLOW = Settings.Secure.UWU_APP_SENSOR_POLICY_ALLOW;
    public static final int POLICY_DENY_ON_LAUNCH =
            Settings.Secure.UWU_APP_SENSOR_POLICY_DENY_ON_LAUNCH;
    public static final int POLICY_DENY_ALWAYS = Settings.Secure.UWU_APP_SENSOR_POLICY_DENY_ALWAYS;

    private SensorPolicySecureSettings() {}

    public static synchronized ArrayMap<String, Integer> getPolicies(Context context) {
        final Bundle state = UwUAppPolicyManager.snapshot(UserHandle.myUserId());
        if (!UwUAppPolicyManager.migrated(state, UwUAppPolicyManager.FEATURE_SENSOR)) {
            throw new IllegalStateException("App policies not initialized");
        }
        final ArrayMap<String, Integer> result = new ArrayMap<>();
        for (String name : state.keySet()) {
            if (UwUAppPolicyManager.MIGRATIONS.equals(name)) continue;
            result.put(name, UwUAppPolicyManager.policy(state, name, UwUAppPolicyManager.SENSOR));
        }
        return result;
    }

    public static synchronized boolean setPolicy(Context context, String packageName, int policy) {
        try {
            UwUAppPolicyManager.setPolicy(
                    packageName, UserHandle.myUserId(), UwUAppPolicyManager.SENSOR, policy);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
