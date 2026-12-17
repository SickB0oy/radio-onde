package app.onde.radio.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.onde.radio.player.EqPreset
import app.onde.radio.player.PlaybackEngine
import app.onde.radio.ui.theme.Onde

/** Choix du réglage : une pastille par réglage, et l'explication de celui choisi. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EqPicker(status: PlaybackEngine.EqStatus, onPick: (EqPreset) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EqPreset.entries.forEach { p -> Pill(p.label, selected = p == status.choice) { onPick(p) } }
        }
        Text(status.choice.description, fontSize = 13.sp, color = Onde.TextSoft)
        if (status.choice == EqPreset.AUTO) {
            Text("Pour cette station : ${status.active.label}", fontSize = 13.sp, color = Onde.Accent, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Petite étiquette sous les commandes du lecteur ; un toucher ouvre le choix du réglage. */
@Composable
fun EqChip(status: PlaybackEngine.EqStatus, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = if (status.choice == EqPreset.AUTO) "${status.active.label} · auto" else status.active.label
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .border(1.dp, Onde.Line, RoundedCornerShape(50))
            .clickable(role = Role.Button, onClickLabel = "Changer le réglage de l'égaliseur", onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = Onde.Accent, modifier = Modifier.size(16.dp))
        Text("Égaliseur : $label", fontSize = 13.sp, color = Onde.TextSoft)
    }
}

@Composable
fun EqDialog(status: PlaybackEngine.EqStatus, onPick: (EqPreset) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Onde.Surface2,
        title = { Text("Égaliseur") },
        text = { EqPicker(status, onPick) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer", color = Onde.Accent) } },
    )
}
