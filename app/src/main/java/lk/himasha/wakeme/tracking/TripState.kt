package lk.himasha.wakeme.tracking

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import lk.himasha.wakeme.core.TripConfig
import lk.himasha.wakeme.core.TripProgress

sealed interface TripStatus {
    data object Idle : TripStatus
    data class Active(
        val config: TripConfig,
        val destinationName: String,
        val progress: TripProgress?,
        /** True until the first usable GPS fix, or when fixes stop arriving. */
        val waitingForGps: Boolean,
        val alarming: Boolean,
    ) : TripStatus
}

/** Live trip state shared between the tracking service and the UI (same process). */
object TripState {
    private val _status = MutableStateFlow<TripStatus>(TripStatus.Idle)
    val status: StateFlow<TripStatus> = _status.asStateFlow()

    internal fun set(status: TripStatus) {
        _status.value = status
    }
}
