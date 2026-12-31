package pl.btmap.core.telephony

import android.os.Build
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellIdentityNr
import android.telephony.CellSignalStrengthNr
import pl.btmap.core.model.Cell
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.CellSignal
import pl.btmap.core.model.Plmn
import pl.btmap.core.model.Rat
import pl.btmap.core.radio.Bands
import pl.btmap.core.radio.CellMath

/** Converts framework [CellInfo] objects into the core [Cell] model. */
internal object CellInfoParser {

    private const val UNAVAILABLE = CellInfo.UNAVAILABLE
    private const val UNAVAILABLE_LONG = CellInfo.UNAVAILABLE_LONG

    private fun Int.orNull(): Int? = takeIf { it != UNAVAILABLE }
    private fun Long.orNull(): Long? = takeIf { it != UNAVAILABLE_LONG }

    /** Some modems (MIUI/MediaTek) report the field maximum instead of UNAVAILABLE for neighbours. */
    private fun Int.orNullBelow(max: Int): Int? = orNull()?.takeIf { it in 0 until max }
    private fun Long.orNullBelow(max: Long): Long? = orNull()?.takeIf { it in 0 until max }

    /**
     * RSRP / SS-RSRP inside the 3GPP range (-140..-44 dBm). The top value -44 is what modems report
     * while switching cells, never a real reading, so it is treated as missing.
     */
    fun Int.rsrpOrNull(): Int? = orNull()?.takeIf { it in -156 until -44 }

    fun parse(info: CellInfo): Cell? = when {
        info is CellInfoLte -> lte(info)
        info is CellInfoWcdma -> wcdma(info)
        info is CellInfoGsm -> gsm(info)
        // 5G cells exist from Android 10; the class is not even looked at before.
        Build.VERSION.SDK_INT >= 29 && info is CellInfoNr -> nr(info)
        else -> null // CDMA / TD-SCDMA are not used in our region.
    }

    /** When the modem measured the cell (elapsed realtime, ns); the millisecond getter is Android 11+. */
    @Suppress("DEPRECATION")
    private fun stamp(info: CellInfo): Long =
        if (Build.VERSION.SDK_INT >= 30) info.timestampMillis * 1_000_000 else info.timeStamp

    private fun role(info: CellInfo): CellRole = when (info.cellConnectionStatus) {
        CellInfo.CONNECTION_PRIMARY_SERVING -> CellRole.PRIMARY
        CellInfo.CONNECTION_SECONDARY_SERVING -> CellRole.SECONDARY
        else -> if (info.isRegistered) CellRole.PRIMARY else CellRole.NEIGHBOUR
    }

    private fun lte(info: CellInfoLte): Cell {
        val id = info.cellIdentity
        val s = info.cellSignalStrength
        // A cell id of 0 is what several modems put in for an SCell they do not identify: unknown, not "0:0".
        val eci = id.ci.orNullBelow(268_435_455)?.takeIf { it > 0 }?.toLong()
        val split = eci?.let(CellMath::splitEci)
        val earfcn = id.earfcn.orNull()
        val reportedBands = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) id.bands else null
        val ta = s.timingAdvance.orNullBelow(CellMath.MAX_LTE_TA)
        return Cell(
            identity = CellIdentity(
                rat = Rat.LTE,
                plmn = Plmn.of(id.mccString, id.mncString),
                cid = eci,
                nodeId = split?.first,
                localCellId = split?.second,
                areaCode = id.tac.orNullBelow(16_777_215)?.takeIf { it != 65_535 },
                physicalId = id.pci.orNull(),
                channel = earfcn,
                band = Bands.lte(earfcn, reportedBands),
                bandwidthKhz = id.bandwidth.orNull()?.takeIf { it > 0 },
                operatorAlpha = id.operatorAlphaLong?.toString(),
            ),
            signal = CellSignal(
                rssi = if (Build.VERSION.SDK_INT >= 29) s.rssi.orNull() else null,
                rsrp = s.rsrp.rsrpOrNull(),
                rsrq = s.rsrq.orNull(),
                snr = s.rssnr.orNull(),
                cqi = s.cqi.orNull(),
                timingAdvance = ta,
                level = s.level,
            ),
            role = role(info),
            taDistanceMeters = CellMath.lteTaMeters(ta),
            timestampNanos = stamp(info),
        )
    }

    @androidx.annotation.RequiresApi(29)
    private fun nr(info: CellInfoNr): Cell {
        val s = info.cellSignalStrength as CellSignalStrengthNr
        val taMicros = if (Build.VERSION.SDK_INT >= 34) s.timingAdvanceMicros.orNull() else null
        return Cell(
            identity = nrIdentity(info.cellIdentity as CellIdentityNr),
            signal = nrSignal(s, taMicros),
            role = role(info),
            taDistanceMeters = CellMath.nrTaMeters(taMicros),
            timestampNanos = stamp(info),
        )
    }

    @androidx.annotation.RequiresApi(29)
    fun nrIdentity(id: CellIdentityNr): CellIdentity {
        // 2^28-1 is a further "unknown" value some modems use (shows as gNB 65535:4095).
        val nci = id.nci.orNullBelow(68_719_476_735L)?.takeIf { it > 0 && it != 268_435_455L }
        val plmn = Plmn.of(id.mccString, id.mncString)
        val split = nci?.let { CellMath.splitNci(it, plmn) }
        val arfcn = id.nrarfcn.orNull()
        val reportedBands = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) id.bands else null
        return CellIdentity(
            rat = Rat.NR,
            plmn = plmn,
            cid = nci,
            nodeId = split?.first,
            localCellId = split?.second,
            areaCode = id.tac.orNullBelow(16_777_215)?.takeIf { it != 65_535 },
            physicalId = id.pci.orNull(),
            channel = arfcn,
            band = Bands.nr(arfcn, reportedBands),
            operatorAlpha = id.operatorAlphaLong?.toString(),
        )
    }

    @androidx.annotation.RequiresApi(29)
    fun nrSignal(s: CellSignalStrengthNr, taMicros: Int? = null) = CellSignal(
        ssRsrp = s.ssRsrp.rsrpOrNull(),
        ssRsrq = s.ssRsrq.orNull(),
        ssSinr = s.ssSinr.orNull(),
        csiRsrp = s.csiRsrp.rsrpOrNull(),
        csiRsrq = s.csiRsrq.orNull(),
        csiSinr = s.csiSinr.orNull(),
        timingAdvanceMicros = taMicros,
        level = s.level,
    )

    private fun wcdma(info: CellInfoWcdma): Cell {
        val id = info.cellIdentity
        val s = info.cellSignalStrength
        val ci = id.cid.orNullBelow(268_435_455)?.takeIf { it > 0 }?.toLong()
        val split = ci?.let(CellMath::splitUmtsCi)
        val uarfcn = id.uarfcn.orNull()
        return Cell(
            identity = CellIdentity(
                rat = Rat.WCDMA,
                plmn = Plmn.of(id.mccString, id.mncString),
                cid = ci,
                nodeId = split?.first,
                localCellId = split?.second,
                areaCode = id.lac.orNullBelow(65_535),
                physicalId = id.psc.orNull(),
                channel = uarfcn,
                band = Bands.umts(uarfcn),
                operatorAlpha = id.operatorAlphaLong?.toString(),
            ),
            signal = CellSignal(
                rscp = s.dbm.orNull(),
                ecno = if (Build.VERSION.SDK_INT >= 30) s.ecNo.orNull() else null,
                level = s.level,
            ),
            role = role(info),
            taDistanceMeters = null,
            timestampNanos = stamp(info),
        )
    }

    private fun gsm(info: CellInfoGsm): Cell {
        val id = info.cellIdentity
        val s = info.cellSignalStrength
        val arfcn = id.arfcn.orNull()
        val ta = s.timingAdvance.orNull()
        return Cell(
            identity = CellIdentity(
                rat = Rat.GSM,
                plmn = Plmn.of(id.mccString, id.mncString),
                cid = id.cid.orNullBelow(65_535)?.takeIf { it > 0 }?.toLong(),
                nodeId = null,
                localCellId = null,
                areaCode = id.lac.orNullBelow(65_535),
                physicalId = id.bsic.orNull(),
                channel = arfcn,
                band = Bands.gsm(arfcn),
                operatorAlpha = id.operatorAlphaLong?.toString(),
            ),
            signal = CellSignal(
                rssi = s.dbm.orNull(),
                ber = if (Build.VERSION.SDK_INT >= 29) s.bitErrorRate.orNull() else null,
                timingAdvance = ta,
                level = s.level,
            ),
            role = role(info),
            taDistanceMeters = CellMath.gsmTaMeters(ta),
            timestampNanos = stamp(info),
        )
    }
}
