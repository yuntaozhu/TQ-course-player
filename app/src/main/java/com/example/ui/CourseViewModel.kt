package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.Course
import com.example.data.CourseRepository
import com.example.data.CourseScanResult
import com.example.ui.playback.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CourseViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getDatabase(application)
    private val repository = CourseRepository(application, db.courseDao())

    val isUDiskConnected = MutableStateFlow(true)
    val selectedCategory = MutableStateFlow("全部")
    val searchQuery = MutableStateFlow("")
    val activePlayingCourse = MutableStateFlow<Course?>(null)
    val currentNavTab = MutableStateFlow(0) // 0: Home, 1: History, 2: Settings

    val currentMode = MutableStateFlow(PlaybackMode.AUTO)
    val autoReadOnFlip = MutableStateFlow(true)
    val showModeSelectionDialog = MutableStateFlow(false)

    // Strategy Pattern: Mode Handler
    val modeHandler: StateFlow<PlaybackModeState> = currentMode
        .combine(MutableStateFlow(Unit)) { mode, _ ->
            when (mode) {
                PlaybackMode.AUTO -> AutoPlaybackState()
                PlaybackMode.VOICE -> VoicePlaybackState()
                PlaybackMode.MANUAL_REMOTE -> ManualPlaybackState()
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, AutoPlaybackState())
    
    private val _classroomCommand = MutableSharedFlow<ClassroomCommand>(extraBufferCapacity = 1)
    val classroomCommand: SharedFlow<ClassroomCommand> = _classroomCommand.asSharedFlow()

    fun setPlaybackMode(mode: PlaybackMode) {
        currentMode.value = mode
    }

    fun handleRemoteCommand(command: ClassroomCommand) {
        viewModelScope.launch {
            _classroomCommand.emit(command)
        }
    }

    val allCourses: StateFlow<List<Course>> = repository.allCourses
        .combine(selectedCategory) { courses, cat ->
            if (cat == "全部") courses else courses.filter { it.category == cat }
        }
        .combine(searchQuery) { courses, query ->
            if (query.isBlank()) courses else courses.filter {
                it.title.contains(query, ignoreCase = true) ||
                        it.description.contains(query, ignoreCase = true)
            }
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val playHistory: StateFlow<List<Course>> = repository.playHistory
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val lastScanResult = MutableStateFlow<CourseScanResult?>(null)
    val isScanning = MutableStateFlow(false)

    init {
        rescanStorage()
    }

    fun rescanStorage(onDone: ((CourseScanResult) -> Unit)? = null) {
        viewModelScope.launch {
            val result = rescanStorageAwait()
            onDone?.invoke(result)
        }
    }

    suspend fun rescanStorageAwait(): CourseScanResult {
        if (isScanning.value) {
            return lastScanResult.value
                ?: CourseScanResult(0, emptyList(), emptyList())
        }
        isScanning.value = true
        return try {
            val result = repository.scanStorageForCourses()
            lastScanResult.value = result
            isUDiskConnected.value = result.hasCourses || result.rootsUsed.isNotEmpty()
            result
        } catch (e: Throwable) {
            e.printStackTrace()
            val failed = CourseScanResult(0, emptyList(), emptyList())
            lastScanResult.value = failed
            failed
        } finally {
            isScanning.value = false
        }
    }

    fun setUDiskStatus(mounted: Boolean) {
        isUDiskConnected.value = mounted
        if (!mounted) {
            // Safety: If current playing course is from U-Disk, pause or ask user
            activePlayingCourse.value?.let { course ->
                if (!course.contentUrlOrPath.startsWith("http")) {
                    // Local file from disconnected UDisk
                    closePlayer()
                }
            }
        }
    }

    fun selectCategory(category: String) {
        selectedCategory.value = category
    }

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun startPlaying(course: Course) {
        activePlayingCourse.value = course
        viewModelScope.launch {
            try {
                repository.updateCourseProgress(course.id, course.lastPosition, course.totalDuration)
            } catch (e: Throwable) {
                e.printStackTrace()
            }
        }
    }

    fun closePlayer() {
        activePlayingCourse.value = null
    }

    fun saveProgress(position: Long, duration: Long) {
        val course = activePlayingCourse.value ?: return
        viewModelScope.launch {
            try {
                repository.updateCourseProgress(course.id, position, duration)
            } catch (e: Throwable) {
                e.printStackTrace()
            }
        }
    }

    fun setNavTab(tab: Int) {
        currentNavTab.value = tab
    }

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(CourseViewModel::class.java)) {
                @Suppress("UNCHECKED_CAST")
                return CourseViewModel(application) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
