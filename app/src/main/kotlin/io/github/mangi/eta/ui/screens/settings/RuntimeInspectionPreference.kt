package io.github.mangi.eta.ui.screens.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.device.RootAccessStatus
import io.github.mangi.eta.agent.device.RuntimeInspectionProbe
import io.github.mangi.eta.agent.device.RuntimeInspectionStatus
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.ui.components.EtaActionPreference

/** 总开关下方的就地自检入口；只观察 RootAccess，不主动发起 Root 授权。 */
@Composable
internal fun RuntimeInspectionConnectionPreference(
    context: Context,
    preferences: SharedPreferences?,
) {
    val appContext = context.applicationContext
    val key = Prefs.Keys.AGENT_RUNTIME_INSPECT
    val default = Prefs.Keys.BOOLEAN_DEFAULTS[key] ?: true
    var inspectionEnabled by remember(preferences) {
        mutableStateOf(preferences?.getBoolean(key, default) ?: default)
    }
    DisposableEffect(preferences) {
        val target = preferences ?: return@DisposableEffect onDispose {}
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { changed, changedKey ->
            if (changedKey == key) inspectionEnabled = changed.getBoolean(key, default)
        }
        target.registerOnSharedPreferenceChangeListener(listener)
        onDispose { target.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    val probe = remember(appContext) { RuntimeInspectionProbe.shared(appContext) }
    val root by RootAccess.state.collectAsStateWithLifecycle()
    val status by probe.status.collectAsStateWithLifecycle()
    LaunchedEffect(probe, inspectionEnabled, root.isGranted) {
        if (inspectionEnabled && root.isGranted) probe.probe()
    }

    val currentStatus = status
    val summary = when {
        !inspectionEnabled -> stringResource(R.string.settings_runtime_inspect_check_disabled)
        root.isChecking || root.status == RootAccessStatus.UNKNOWN ->
            stringResource(R.string.capability_root_checking)
        !root.isGranted -> stringResource(R.string.settings_runtime_inspect_check_root_required)
        currentStatus is RuntimeInspectionStatus.Checking ->
            stringResource(R.string.settings_runtime_inspect_checking)
        currentStatus is RuntimeInspectionStatus.Ready &&
            !currentStatus.version.isNullOrBlank() ->
            stringResource(
                R.string.settings_runtime_inspect_check_ready_version,
                currentStatus.version.orEmpty(),
            )
        currentStatus is RuntimeInspectionStatus.Ready ->
            stringResource(R.string.settings_runtime_inspect_check_ready)
        currentStatus is RuntimeInspectionStatus.RootRequired ->
            stringResource(R.string.settings_runtime_inspect_check_root_required)
        currentStatus is RuntimeInspectionStatus.Failed -> currentStatus.message
        else -> stringResource(R.string.settings_runtime_inspect_check_idle)
    }
    val canProbe = inspectionEnabled && root.isGranted &&
        currentStatus !is RuntimeInspectionStatus.Checking
    EtaActionPreference(
        title = stringResource(R.string.settings_runtime_inspect_check),
        summary = summary,
        actionLabel = if (canProbe) {
            stringResource(R.string.settings_runtime_inspect_check_action)
        } else {
            null
        },
        enabled = canProbe,
        onClick = if (canProbe) ({ probe.probe() }) else null,
    )
}
