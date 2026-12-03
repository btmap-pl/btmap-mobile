package pl.btmap.mobile.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.stations.StationDb
import pl.btmap.mobile.ui.theme.Btmap

/**
 * What the station database (BTSearch / BTMap / own .ntm) says differently about a cell than the
 * network reports now: the database value of TAC/LAC, PCI and channel where they differ. A value
 * missing on either side is no difference.
 */
data class DbChanges(val area: String? = null, val pci: String? = null, val channel: String? = null) {
    val any: Boolean get() = area != null || pci != null || channel != null

    companion object {
        fun of(id: CellIdentity, db: StationDb.CellRecord?): DbChanges {
            if (db == null) return DbChanges()
            fun diff(dbValue: Int?, live: Int?) = if (dbValue != null && live != null && dbValue != live) dbValue.toString() else null
            return DbChanges(diff(db.area, id.areaCode), diff(db.pci, id.physicalId), diff(db.channel, id.channel))
        }
    }
}

/** A value that differs from the database: the database value struck through in red, then the current one. */
@Composable
fun ChangedValue(old: String, new: String, style: TextStyle = MaterialTheme.typography.bodyLarge) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(old, style = style.copy(fontSize = style.fontSize * 0.88f), color = Btmap.colors.bad, textDecoration = TextDecoration.LineThrough)
        Text(" ", style = style)
        Text(new, style = style, fontWeight = FontWeight.Medium)
    }
}
