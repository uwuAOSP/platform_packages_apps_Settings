/*
 * SPDX-FileCopyrightText: The uwuAOSP Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settings.bluetooth

import android.app.PendingIntent
import android.content.Context
import android.util.Log
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.android.settings.bluetooth.ui.composable.Icon
import com.android.settings.bluetooth.ui.model.DeviceSettingPreferenceModel
import com.android.settings.spa.preference.ComposeGroupSectionPreference
import com.android.settingslib.bluetooth.devicesettings.shared.model.ToggleModel
import org.uwuaosp.compose.settingslib.ConnectedChoice
import org.uwuaosp.compose.settingslib.ConnectedChoiceExtras
import org.uwuaosp.compose.settingslib.ConnectedChoiceGroup
import org.uwuaosp.compose.settingslib.ConnectedChoiceHint

internal class ConnectedBluetoothChoicePreference(context: Context) :
    ComposeGroupSectionPreference(context) {
    private data class Binding(
        val model: DeviceSettingPreferenceModel.MultiTogglePreference,
        val onSelect: (Int) -> Unit,
        val onReselect: (Int, PendingIntent) -> Unit,
    )

    private val binding = mutableStateOf<Binding?>(null)
    private val hints = context.getSharedPreferences("bluetooth_choice_hints", Context.MODE_PRIVATE)

    init {
        setContent {
            binding.value?.let { (model, onSelect, onReselect) ->
                val choices = model.toggles.mapIndexed { index, toggle ->
                    val action = toggle.reselectAction()
                    val hintId = toggle.extras.getString(ConnectedChoiceExtras.HINT_ID)
                    val hintText = toggle.extras.getString(ConnectedChoiceExtras.HINT_TEXT)
                    val hint = if (action != null && !hintId.isNullOrBlank() && !hintText.isNullOrBlank()) {
                        ConnectedChoiceHint("${action.creatorPackage}:$hintId", hintText)
                    } else null
                    ConnectedChoice(
                        label = toggle.label,
                        icon = { Icon(toggle.icon, Modifier.size(24.dp)) },
                        reselect = action?.let { { onReselect(index, it) } },
                        reselectLabel = toggle.extras.getString(ConnectedChoiceExtras.ACTION_LABEL),
                        hint = hint,
                    )
                }
                ConnectedChoiceGroup(
                    choices = choices,
                    selectedIndex = model.selectedIndex.takeIf {
                        model.isActive && it in choices.indices
                    },
                    enabled = model.isAllowedChangingState,
                    onSelect = onSelect,
                    shouldShowHint = { !hints.getBoolean(it, false) },
                    onHintShown = { hints.edit().putBoolean(it, true).apply() },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }

    fun bind(
        model: DeviceSettingPreferenceModel.MultiTogglePreference,
        onSelect: (Int) -> Unit,
        onReselect: (Int, PendingIntent) -> Unit,
    ) {
        binding.value = Binding(model, onSelect, onReselect)
    }

    companion object {
        fun supports(model: DeviceSettingPreferenceModel.MultiTogglePreference): Boolean =
            model.toggles.any { it.reselectAction() != null }

        private fun ToggleModel.reselectAction(): PendingIntent? = try {
            extras.getParcelable(ConnectedChoiceExtras.RESELECT_ACTION, PendingIntent::class.java)
                ?.takeIf { it.isActivity && it.isImmutable }
        } catch (e: RuntimeException) {
            Log.w("ConnectedBluetoothChoice", "Invalid choice action", e)
            null
        }
    }
}
