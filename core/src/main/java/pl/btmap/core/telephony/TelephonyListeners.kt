package pl.btmap.core.telephony

import android.annotation.SuppressLint
import android.telephony.CellInfo
import android.telephony.PhoneStateListener
import android.telephony.ServiceState
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import java.util.concurrent.Executor

/**
 * Listening to a SIM's cells, signal and service state: TelephonyCallback on Android 12+, the older
 * PhoneStateListener on Android 9–11. Kept apart so a phone never loads a class its system lacks.
 * Each returns how to stop listening.
 */
internal object TelephonyListeners {

    @RequiresApi(31)
    @SuppressLint("MissingPermission")
    fun registerCallback(
        tm: TelephonyManager,
        executor: Executor,
        onCellInfo: (List<CellInfo>) -> Unit,
        onSignal: (SignalStrength) -> Unit,
        onDisplay: (Int) -> Unit,
        onService: (ServiceState) -> Unit,
    ): () -> Unit {
        val callback = object : TelephonyCallback(),
            TelephonyCallback.CellInfoListener,
            TelephonyCallback.SignalStrengthsListener,
            TelephonyCallback.DisplayInfoListener,
            TelephonyCallback.ServiceStateListener {
            override fun onCellInfoChanged(cellInfo: MutableList<CellInfo>) = onCellInfo(cellInfo.toList())
            override fun onSignalStrengthsChanged(signalStrength: SignalStrength) = onSignal(signalStrength)
            override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) = onDisplay(telephonyDisplayInfo.overrideNetworkType)
            override fun onServiceStateChanged(serviceState: ServiceState) = onService(serviceState)
        }
        tm.registerTelephonyCallback(executor, callback)
        return { tm.unregisterTelephonyCallback(callback) }
    }

    /** Android 9–11. Must be called on a thread with a Looper (the listener posts to it). */
    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    fun registerLegacy(
        tm: TelephonyManager,
        onCellInfo: (List<CellInfo>) -> Unit,
        onSignal: (SignalStrength) -> Unit,
        onService: (ServiceState) -> Unit,
    ): () -> Unit {
        val listener = object : PhoneStateListener() {
            override fun onCellInfoChanged(cellInfo: MutableList<CellInfo>?) = onCellInfo(cellInfo.orEmpty().toList())
            override fun onSignalStrengthsChanged(signalStrength: SignalStrength?) { signalStrength?.let(onSignal) }
            override fun onServiceStateChanged(serviceState: ServiceState?) { serviceState?.let(onService) }
        }
        tm.listen(
            listener,
            PhoneStateListener.LISTEN_CELL_INFO or PhoneStateListener.LISTEN_SIGNAL_STRENGTHS or PhoneStateListener.LISTEN_SERVICE_STATE,
        )
        return { tm.listen(listener, PhoneStateListener.LISTEN_NONE) }
    }
}
