package com.himproduction.vanibook

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class VoiceOption(
    val name: String,
    val title: String,
    val subtitle: String,
    val isOffline: Boolean,
    val quality: Int
)

data class PlaybackState(
    val bookId: Long = -1L,
    val bookTitle: String = "",
    val totalParagraphs: Int = 0,
    val currentParagraph: Int = 0,
    val isPlaying: Boolean = false,
    val speechRate: Float = 1.0f,
    val readingMode: ReadingMode = ReadingMode.AUTO,
    val statusText: String = "Ready",
    val sleepRemainingSec: Int = 0,
    val translationRevision: Long = 0L
)

object PlaybackController {
    @Volatile
    var isServiceAlive: Boolean = false

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state

    private val _hindiVoices = MutableStateFlow<List<VoiceOption>>(emptyList())
    val hindiVoices: StateFlow<List<VoiceOption>> = _hindiVoices

    private val _englishVoices = MutableStateFlow<List<VoiceOption>>(emptyList())
    val englishVoices: StateFlow<List<VoiceOption>> = _englishVoices

    fun update(transform: (PlaybackState) -> PlaybackState) {
        _state.value = transform(_state.value)
    }

    fun setVoices(hindi: List<VoiceOption>, english: List<VoiceOption>) {
        _hindiVoices.value = hindi
        _englishVoices.value = english
    }
}
