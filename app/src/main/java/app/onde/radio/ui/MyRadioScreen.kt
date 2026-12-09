package app.onde.radio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.onde.radio.data.LibraryData
import app.onde.radio.data.Station
import app.onde.radio.ui.theme.Onde

/** Les deux parties de « Ma radio ». */
enum class MyRadioPart(val label: String) { Stations("Mes stations"), Titles("Mes titres") }

/** Favoris et historique des titres, réunis dans un seul onglet. */
@Composable
fun MyRadioScreen(
    library: LibraryData,
    part: MyRadioPart,
    onPart: (MyRadioPart) -> Unit,
    onPlay: (Station) -> Unit,
    onAddCustom: (name: String, url: String) -> Unit,
    onToggleSaved: (Long) -> Unit,
) {
    val header: @Composable () -> Unit = {
        Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Ma radio", fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Segmented(part, onPart)
        }
    }
    when (part) {
        MyRadioPart.Stations -> FavoritesScreen(library = library, onPlay = onPlay, onAddCustom = onAddCustom, header = header)
        MyRadioPart.Titles -> HistoryScreen(library = library, onToggleSaved = onToggleSaved, header = header)
    }
}

@Composable
private fun Segmented(part: MyRadioPart, onPart: (MyRadioPart) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Onde.Surface2)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MyRadioPart.entries.forEach { p ->
            val active = p == part
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (active) Onde.Accent else Onde.Surface2)
                    .clickable(role = Role.Tab) { onPart(p) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    p.label,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (active) Onde.Ink else Onde.TextSoft,
                )
            }
        }
    }
}
