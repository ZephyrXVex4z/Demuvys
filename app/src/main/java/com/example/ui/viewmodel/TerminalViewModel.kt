package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.preferences.ScriptRepository
import com.example.data.preferences.SettingsRepository
import com.example.terminal.TerminalEngine
import com.example.terminal.TerminalLine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel de la Terminal integrada y gestor de scripts (.zx).
 */
class TerminalViewModel(
    private val terminalEngine: TerminalEngine,
    private val scriptRepository: ScriptRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    val lines: StateFlow<List<TerminalLine>> = terminalEngine.lines
    val history: StateFlow<List<String>> = terminalEngine.history

    val startupScriptName: StateFlow<String> = settingsRepository.settingsFlow
        .map { it.startupScriptName }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "startup.zx")

    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    private val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions: StateFlow<List<String>> = _suggestions.asStateFlow()

    private val _scripts = MutableStateFlow<List<String>>(emptyList())
    val scripts: StateFlow<List<String>> = _scripts.asStateFlow()

    private val _editingScriptName = MutableStateFlow("startup.zx")
    val editingScriptName: StateFlow<String> = _editingScriptName.asStateFlow()

    private val _editingScriptContent = MutableStateFlow("")
    val editingScriptContent: StateFlow<String> = _editingScriptContent.asStateFlow()

    init {
        refreshSuggestions("")
        refreshScripts()
    }

    fun onInputChanged(text: String) {
        _inputText.value = text
        refreshSuggestions(text)
    }

    private fun refreshSuggestions(text: String) {
        viewModelScope.launch {
            _suggestions.value = terminalEngine.getAutocompleteSuggestions(text)
        }
    }

    fun applySuggestion(suggestion: String) {
        val current = _inputText.value
        val lastSpace = current.lastIndexOf(' ')
        val updated = if (lastSpace == -1) {
            "$suggestion "
        } else {
            current.substring(0, lastSpace + 1) + "$suggestion "
        }
        onInputChanged(updated)
    }

    fun submitCommand(commandOverride: String? = null) {
        val cmd = (commandOverride ?: _inputText.value).trim()
        if (cmd.isEmpty()) return
        if (commandOverride == null) {
            onInputChanged("")
        }
        viewModelScope.launch {
            terminalEngine.executeCommand(cmd)
            refreshScripts()
        }
    }

    fun refreshScripts() {
        viewModelScope.launch {
            _scripts.value = scriptRepository.listScripts()
        }
    }

    fun openScriptForEditing(name: String) {
        viewModelScope.launch {
            _editingScriptName.value = name
            _editingScriptContent.value = scriptRepository.readScript(name).orEmpty()
        }
    }

    fun saveAndOptionallyRunScript(name: String, content: String, runNow: Boolean) {
        viewModelScope.launch {
            val savedName = scriptRepository.saveScript(name, content)
            refreshScripts()
            if (runNow) {
                terminalEngine.executeCommand("script run $savedName")
            }
        }
    }

    fun setAsStartupScript(name: String) {
        viewModelScope.launch {
            settingsRepository.setStartupScriptName(name)
            terminalEngine.executeCommand("script startup $name")
        }
    }

    fun deleteScript(name: String) {
        viewModelScope.launch {
            scriptRepository.deleteScript(name)
            refreshScripts()
        }
    }
}
