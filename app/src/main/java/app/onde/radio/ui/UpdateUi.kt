package app.onde.radio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.onde.radio.BuildConfig
import app.onde.radio.ui.theme.Onde
import app.onde.radio.update.UpdateState
import app.onde.radio.update.Updater

/** Bandeau discret au-dessus du mini-lecteur quand une nouvelle version est prête. */
@Composable
fun UpdateBanner(updater: Updater) {
    if (!updater.enabled) return
    val state by updater.state.collectAsStateWithLifecycle()
    val dismissed by updater.dismissed.collectAsStateWithLifecycle()

    when (val s = state) {
        is UpdateState.Available -> if (dismissed != s.version) {
            BannerCard {
                BannerText("Nouvelle version ${s.version}", "Gratuite, en un toucher", Modifier.weight(1f))
                Pill("Mettre à jour") { updater.install(s) }
                CircleIconButton(Icons.Rounded.Close, "Plus tard", { updater.dismiss(s.version) }, size = 36.dp, iconSize = 18.dp)
            }
        }
        is UpdateState.NeedsPermission -> BannerCard {
            BannerText(
                "Une autorisation à donner",
                "Active « Autoriser depuis cette source » pour Radio Onde, puis reviens ici.",
                Modifier.weight(1f),
            )
            Pill("Ouvrir") { updater.openPermissionSettings() }
            CircleIconButton(Icons.Rounded.Close, "Annuler", updater::cancel, size = 36.dp, iconSize = 18.dp)
        }
        is UpdateState.Downloading -> BannerCard {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BannerText("Téléchargement de la version ${s.version}", "${(s.progress * 100).toInt()} %")
                Progress(s.progress)
            }
            CircleIconButton(Icons.Rounded.Close, "Annuler", updater::cancel, size = 36.dp, iconSize = 18.dp)
        }
        is UpdateState.Installing -> BannerCard {
            BannerText("Installation de la version ${s.version}", "Confirme dans la fenêtre d'Android.", Modifier.weight(1f))
        }
        is UpdateState.Failed -> if (s.retry != null && dismissed != s.retry.version) {
            BannerCard {
                BannerText("Mise à jour interrompue", s.message, Modifier.weight(1f))
                Pill("Réessayer") { updater.install(s.retry) }
                CircleIconButton(Icons.Rounded.Close, "Plus tard", { updater.dismiss(s.retry.version) }, size = 36.dp, iconSize = 18.dp)
            }
        }
        else -> Unit
    }
}

/** Rubrique « Mises à jour » des réglages. */
@Composable
fun UpdateSection(updater: Updater) {
    val state by updater.state.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Mises à jour")
        if (!updater.enabled) {
            InfoCard("Version ${BuildConfig.VERSION_NAME}", "Les mises à jour arrivent par Google Play.")
            return@Column
        }
        when (val s = state) {
            is UpdateState.Available -> {
                InfoCard(
                    "Version ${s.version} disponible",
                    s.notes.ifBlank { "Tu as la version ${BuildConfig.VERSION_NAME}." } +
                        if (s.size > 0) "\nTaille : ${"%.1f".format(s.size / 1_048_576f)} Mo" else "",
                )
                ActionRow("Télécharger et installer") { updater.install(s) }
            }
            is UpdateState.Downloading -> {
                InfoCard("Téléchargement de la version ${s.version}", "${(s.progress * 100).toInt()} %")
                Progress(s.progress)
                ActionRow("Annuler", updater::cancel)
            }
            is UpdateState.Installing ->
                InfoCard("Installation de la version ${s.version}", "Confirme dans la fenêtre d'Android.")
            is UpdateState.NeedsPermission -> {
                InfoCard(
                    "Une autorisation à donner",
                    "Android demande ton accord pour que Radio Onde installe ses propres mises à jour. " +
                        "Active « Autoriser depuis cette source », puis reviens : l'installation reprend toute seule.",
                )
                ActionRow("Ouvrir le réglage", updater::openPermissionSettings)
            }
            UpdateState.Checking -> InfoCard("Version ${BuildConfig.VERSION_NAME}", "Recherche en cours…")
            UpdateState.UpToDate -> {
                InfoCard("Version ${BuildConfig.VERSION_NAME}", "Tu as la dernière version.")
                ActionRow("Vérifier à nouveau") { updater.check(manual = true) }
            }
            is UpdateState.Failed -> {
                InfoCard("Version ${BuildConfig.VERSION_NAME}", s.message)
                ActionRow("Réessayer") { s.retry?.let(updater::install) ?: updater.check(manual = true) }
            }
            UpdateState.Idle -> {
                InfoCard(
                    "Version ${BuildConfig.VERSION_NAME}",
                    "Radio Onde vérifie les nouvelles versions à chaque ouverture et te les propose en bas de l'écran.",
                )
                ActionRow("Rechercher une mise à jour") { updater.check(manual = true) }
            }
        }
    }
}

@Composable
private fun BannerCard(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        Modifier
            .padding(start = 12.dp, end = 12.dp, top = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Onde.Surface2)
            .border(1.dp, Onde.Accent.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun BannerText(title: String, body: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(body, fontSize = 12.sp, color = Onde.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Pill(label: String, onClick: () -> Unit) {
    Text(
        label,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Onde.Accent)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = Onde.Ink,
        maxLines = 1,
    )
}

@Composable
private fun Progress(value: Float) {
    LinearProgressIndicator(
        progress = { value.coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
        color = Onde.Accent,
        trackColor = Onde.Line,
        strokeCap = StrokeCap.Round,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

@Composable
private fun InfoCard(title: String, body: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Onde.Surface2)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(body, fontSize = 13.sp, color = Onde.TextSoft)
    }
}

@Composable
private fun ActionRow(label: String, onClick: () -> Unit) {
    Text(
        label,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, Onde.Line, RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        color = Onde.Accent,
    )
}
