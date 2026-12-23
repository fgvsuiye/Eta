package io.github.mangi.eta.ui.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import android.app.Application
import android.os.Bundle
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.mangi.eta.data.model.StartupConversationMode
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.state.AgentAppState
import io.github.mangi.eta.ui.state.AgentConversationStore
import io.github.mangi.eta.ui.state.AgentMemoryStore
import io.github.mangi.eta.ui.state.AgentSkillsStore
import io.github.mangi.eta.ui.state.PermissionHealthStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * Activity 级状态所有者；配置变更只重建 UI，不替换正在运行的 Agent 会话。
 *
 * 初始会话区分两类场景：
 * - 真冷启动（`SavedStateHandle` 无会话快照）：遵循用户的 [StartupConversationMode] 选项；
 * - 后台进程回收重建（系统带回 `SavedStateHandle`）：优先还原回收前的会话或空白新对话，避免中途丢现场。
 */
internal class AgentAppViewModel(
    application: Application,
    savedStateHandle: SavedStateHandle,
) : AndroidViewModel(application) {
    val state = AgentAppState(
        context = application,
        scope = viewModelScope,
        initialConversations = AgentConversationStore.load(
            context = application,
            initialSelection = resolveStartupConversationSelection(
                savedSession = savedStateHandle.get<Bundle>(KEY_SESSION_STATE),
                startupMode = resolveStartupConversationMode(),
            ),
        ),
    )
    /** Continue transactions survive disposal of the source conversation composition. */
    internal val continueScope: kotlinx.coroutines.CoroutineScope get() = viewModelScope
    val skills = AgentSkillsStore(application, viewModelScope)

    // 输入栏状态行：MCP 与技能开关宿主（Time-IU 移植，v4.0.0 适配）。
    private var mcpToolItems by mutableStateOf(emptyList<io.github.mangi.eta.ui.model.ToolToggleItem>())
    val toolAccess = io.github.mangi.eta.ui.components.ToolAccessHost(
        mcpItems = { mcpToolItems },
        skillItems = {
            skills.skillsState.skills.filter { it.installed }.map {
                io.github.mangi.eta.ui.model.ToolToggleItem(
                    id = it.id,
                    title = it.name,
                    subtitle = it.description.take(60).takeIf(String::isNotBlank),
                    enabled = it.enabled,
                    kind = io.github.mangi.eta.ui.model.ToolToggleKind.Skill,
                )
            }
        },
        onToggle = { item, enabled ->
            viewModelScope.launch {
                if (item.kind == io.github.mangi.eta.ui.model.ToolToggleKind.Mcp) {
                    runCatching {
                        val server = io.github.mangi.eta.data.repository.McpServerRepository.serverById(item.id) ?: return@launch
                        io.github.mangi.eta.data.repository.McpServerRepository.update(server.copy(enabled = enabled))
                    }
                } else {
                    skills.toggleSkill(item.id, enabled)
                }
            }
        },
    )

    init {
        // 状态行 MCP/技能面板需要技能列表；此前仅 Skills 设置页会刷新，
        // 冷启动后未打开过设置页时面板恒为 0/0。
        skills.refreshSkills()
        viewModelScope.launch {
            runCatching {
                io.github.mangi.eta.data.repository.McpServerRepository.serversFlow().collect { list ->
                    mcpToolItems = list.map {
                        io.github.mangi.eta.ui.model.ToolToggleItem(it.id, it.name, null, it.enabled, io.github.mangi.eta.ui.model.ToolToggleKind.Mcp)
                    }
                }
            }
        }
    }
    val memory = AgentMemoryStore(application, viewModelScope)
    val permissionHealth = PermissionHealthStore(application, viewModelScope)
    private val terminalHost = TerminalSessionHost.get(application)
    val terminalStore = terminalHost.terminal
    val consoleStore = terminalHost.console

    init {
        savedStateHandle.setSavedStateProvider(KEY_SESSION_STATE) {
            Bundle().apply {
                putString(
                    KEY_SELECTED_CONVERSATION_ID,
                    state.conversationPaneState.selectedConversationId,
                )
            }
        }
    }

    companion object {
        internal const val KEY_SESSION_STATE = "eta_conversation_session_state"
        internal const val KEY_SELECTED_CONVERSATION_ID = "selected_conversation_id"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = checkNotNull(this[APPLICATION_KEY])
                AgentAppViewModel(
                    application = application,
                    savedStateHandle = createSavedStateHandle(),
                )
            }
        }
    }
}

private fun resolveStartupConversationMode(): StartupConversationMode =
    RuntimeConfigRepository.cachedStartupConversationMode()
        ?: runBlocking(Dispatchers.IO) { RuntimeConfigRepository.startupConversationMode() }

internal fun resolveStartupConversationSelection(
    savedSession: Bundle?,
    startupMode: StartupConversationMode,
): AgentConversationStore.InitialSelection {
    if (savedSession != null) {
        val restoredId = savedSession
            .getString(AgentAppViewModel.KEY_SELECTED_CONVERSATION_ID)
            ?.takeIf(String::isNotBlank)
        return if (restoredId != null) {
            AgentConversationStore.InitialSelection.Specific(restoredId)
        } else {
            AgentConversationStore.InitialSelection.Blank
        }
    }
    return when (startupMode) {
        StartupConversationMode.NEW_CONVERSATION -> AgentConversationStore.InitialSelection.Blank
        StartupConversationMode.RESUME_LAST -> AgentConversationStore.InitialSelection.Persisted
    }
}
