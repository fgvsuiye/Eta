package io.github.mangi.eta.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.armor.ArmorConfig
import io.github.mangi.eta.agent.armor.ArmorEngine
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SettingsTextField
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 破甲提示词页，版式对齐 `Eta-v4.0.1-mod`：
 * 合并预览（三个开关 + 字数/条数）→ 拒答自动重投上限 → 常驻破甲帧 → 净室帧 → 触发词 → 保存 / 恢复默认。
 * 所有开关与文本都先改内存态，只有点「保存」才落盘。
 */
@Composable
internal fun ArmorSettingsScreen(
    onBack: () -> Unit,
) {
    var purge by remember { mutableStateOf(ArmorConfig.purgeText()) }
    var append by remember { mutableStateOf(ArmorConfig.appendText()) }
    var triggers by remember { mutableStateOf(ArmorConfig.triggersText()) }
    var sticky by remember { mutableStateOf(ArmorConfig.stickyEnabled) }
    var cleanRoom by remember { mutableStateOf(ArmorConfig.cleanRoomEnabled) }
    var retryOn by remember { mutableStateOf(ArmorConfig.retryEnabled) }
    var retryLimit by remember { mutableStateOf(ArmorConfig.retryLimit) }
    var status by remember { mutableStateOf<String?>(null) }

    val triggerCount = remember(triggers) { ArmorEngine.triggerLineCount(triggers) }
    val mergedChars = remember(purge) { if (purge.isBlank()) 0 else purge.length }
    val savedMessage = stringResource(R.string.armor_saved)
    val resetMessage = stringResource(R.string.armor_reset_done)

    ScaffoldPage(
        title = stringResource(R.string.route_armor_prompt),
        onBack = onBack,
    ) {
        item(key = "armor_switches") {
            SmallTitle(text = stringResource(R.string.armor_preview))
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = stringResource(R.string.armor_section_sticky),
                    checked = sticky,
                    onCheckedChange = {
                        sticky = it
                        status = null
                    },
                )
                SwitchPreference(
                    title = stringResource(R.string.armor_section_cleanroom),
                    checked = cleanRoom,
                    onCheckedChange = {
                        cleanRoom = it
                        status = null
                    },
                )
                SwitchPreference(
                    title = stringResource(R.string.armor_retry_limit),
                    checked = retryOn,
                    onCheckedChange = {
                        retryOn = it
                        status = null
                    },
                )
                Text(
                    text = stringResource(R.string.armor_chars, mergedChars) + " · " +
                        stringResource(R.string.armor_trigger_count, triggerCount),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }

        item(key = "armor_retry_limit") {
            SmallTitle(text = stringResource(R.string.armor_retry_limit))
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                // 与 4.0.1-mod 一致：点击在 0→1→…→6→0 之间循环
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            retryLimit = if (retryLimit < ArmorConfig.MAX_RETRY_LIMIT) retryLimit + 1 else 0
                            status = null
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.armor_retry_limit),
                        style = MiuixTheme.textStyles.body1,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = retryLimit.toString(),
                        style = MiuixTheme.textStyles.body1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }

        item(key = "armor_purge") {
            SmallTitle(text = stringResource(R.string.armor_section_sticky))
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    SettingsTextField(
                        label = stringResource(R.string.armor_section_sticky),
                        value = purge,
                        singleLine = false,
                        onChange = {
                            purge = it
                            status = null
                        },
                    )
                }
            }
        }

        item(key = "armor_append") {
            SmallTitle(text = stringResource(R.string.armor_section_cleanroom))
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    SettingsTextField(
                        label = stringResource(R.string.armor_section_cleanroom),
                        value = append,
                        singleLine = false,
                        onChange = {
                            append = it
                            status = null
                        },
                    )
                }
            }
        }

        item(key = "armor_triggers") {
            SmallTitle(text = stringResource(R.string.armor_section_triggers))
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    SettingsTextField(
                        label = stringResource(R.string.armor_section_triggers),
                        value = triggers,
                        singleLine = false,
                        onChange = {
                            triggers = it
                            status = null
                        },
                    )
                }
            }
        }

        item(key = "armor_actions") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    TextButton(
                        text = stringResource(R.string.armor_save),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val p = ArmorConfig.setPurge(purge)
                            val a = ArmorConfig.setAppend(append)
                            val t = ArmorConfig.setTriggers(triggers)
                            val s = ArmorConfig.setStickyEnabled(sticky)
                            val c = ArmorConfig.setCleanRoomEnabled(cleanRoom)
                            val r = ArmorConfig.setRetryEnabled(retryOn)
                            val l = ArmorConfig.setRetryLimit(retryLimit)
                            status = if (p && a && t && s && c && r && l) savedMessage else null
                        },
                    )
                    TextButton(
                        text = stringResource(R.string.armor_reset),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            if (ArmorConfig.resetTexts()) {
                                purge = ArmorConfig.purgeText()
                                append = ArmorConfig.appendText()
                                triggers = ArmorConfig.triggersText()
                                status = resetMessage
                            }
                        },
                    )
                    status?.let { message ->
                        Text(
                            text = message,
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}
