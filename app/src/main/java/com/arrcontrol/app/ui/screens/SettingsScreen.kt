package com.arrcontrol.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.arrcontrol.app.Notifier
import com.arrcontrol.app.data.*
import com.arrcontrol.app.ui.*
import com.arrcontrol.app.ui.theme.C
import com.arrcontrol.app.ui.theme.T
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.TimeUnit

private suspend fun scanHost(host: String): Map<ServiceType, String> = coroutineScope {
    val h = host.trim().removePrefix("http://").removePrefix("https://").trimEnd('/').substringBefore(':')
    val client = Http.base.newBuilder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS).build()
    ServiceType.entries.map { t ->
        async(Dispatchers.IO) {
            val url = "http://$h:${t.defaultPort}"
            runCatching {
                client.newCall(Request.Builder().url("$url/").build()).execute().use { it.code }
            }.getOrNull()?.let { t to url }
        }
    }.awaitAll().filterNotNull().toMap()
}

@Composable
fun SettingsScreen(vm: AppViewModel, nav: NavController) {
    val s = vm.settings
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<ServiceType?>(ServiceType.entries.firstOrNull { !s.of(it).configured }) }
    var showScan by remember { mutableStateOf(false) }

    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.update { it.copy(notifications = granted) }
        Notifier.schedule(ctx, granted)
        toast(if (granted) "Notifiche attive (controllo ogni 15 min)" else "Permesso notifiche negato")
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching {
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(vm.store.toJson(vm.settings).toByteArray()) }
        }.onSuccess { toast("Configurazione esportata") }.onFailure { toast("Esportazione fallita") }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val txt = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
            val parsed = vm.store.fromJson(txt)
            vm.update { parsed }
        }.onSuccess { toast("Configurazione importata") }.onFailure { toast("File non valido") }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.statusBarsPadding(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                BackHeader("Impostazioni", "Server e connessioni", { nav.popBackStack() })
                val shape = RoundedCornerShape(18.dp)
                Row(
                    Modifier.fillMaxWidth().clip(shape).background(C.Surface).border(BorderStroke(1.dp, Color(0xFF343A48)), shape)
                        .clickable { showScan = true }.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(C.InfoBg), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Wifi, null, tint = C.Accent, modifier = Modifier.size(20.dp))
                    }
                    Column {
                        Text("Rileva servizi sulla rete", style = T.bodyStrong)
                        Text("Prova le porte standard su un host (es. 192.168.1.50)", style = T.small)
                    }
                }
            }
        }
        items(ServiceType.entries, key = { it.name }) { t ->
            ServiceCard(vm, vm.settings.of(t), open == t, { open = if (open == t) null else t })
        }
        item { TvCard(vm) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                Text("App", style = T.h3)
                Panel(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Aggiornamento dati", style = T.body.copy(fontSize = 13.sp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(2, 5, 10, 30).forEach { sec ->
                                val sel = s.refreshSec == sec
                                Box(
                                    Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(12.dp)).background(if (sel) C.Accent else C.Surface2)
                                        .clickable { vm.update { it.copy(refreshSec = sec) } },
                                    contentAlignment = Alignment.Center,
                                ) { Text("$sec s", color = if (sel) C.OnAccent else C.Text2, fontSize = 13.sp, style = T.bodyStrong) }
                            }
                        }
                    }
                    HorizontalDivider(color = C.Divider)
                    ToggleRow("Notifiche", "Download completati, server offline", s.notifications) { v ->
                        if (v && Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else { vm.update { it.copy(notifications = v) }; Notifier.schedule(ctx, v) }
                    }
                    HorizontalDivider(color = C.Divider)
                    ToggleRow("Avanzamento download in notifica", "Notifica fissa con barra di avanzamento e pulsante pausa mentre qBittorrent scarica", s.downloadNotification) { v ->
                        vm.update { it.copy(downloadNotification = v) }
                        if (v && Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
                        if (v) com.arrcontrol.app.DownloadMonitor.dismissed = false
                    }
                    HorizontalDivider(color = C.Divider)
                    ToggleRow("Aggiungi tramite Seerr", "Film e serie nuovi vengono cercati e richiesti su Seerr invece che aggiunti direttamente in Radarr/Sonarr", s.addViaSeerr) { v -> vm.update { it.copy(addViaSeerr = v) } }
                    HorizontalDivider(color = C.Divider)
                    ToggleRow("Sblocco con impronta", "Chiede l'impronta all'apertura dell'app", s.biometric) { v -> vm.update { it.copy(biometric = v) } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("Esporta config", { exporter.launch("arrcontrol-config.json") }, Modifier.weight(1f), icon = Icons.Rounded.Upload, height = 46.dp)
                    SecondaryButton("Importa config", { importer.launch(arrayOf("application/json", "*/*")) }, Modifier.weight(1f), icon = Icons.Rounded.FileOpen, height = 46.dp)
                }
                Text("Credenziali cifrate sul dispositivo (Android Keystore). Il file esportato contiene le API key in chiaro: conservalo con cura.", style = T.tiny.copy(color = C.Dim))
            }
        }
        item {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Arr Control $version · licenza MIT", style = T.tiny.copy(color = C.Dim))
                Text("Dati e immagini di film e serie forniti da TMDB tramite Seerr. Questo prodotto usa l'API di TMDB ma non è approvato né certificato da TMDB.", style = T.tiny.copy(color = C.Dim))
                Text("App non ufficiale, non affiliata a Radarr, Sonarr, Prowlarr, qBittorrent, Seerr o LG.", style = T.tiny.copy(color = C.Dim))
            }
        }
    }

    if (showScan) {
        var host by remember { mutableStateOf("192.168.1.") }
        var scanning by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!scanning) showScan = false },
            containerColor = C.Surface,
            title = { Text("Rileva servizi", style = T.h2) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("IP o nome dell'host dove girano i servizi. Verranno provate le porte 7878, 8989, 9696, 8080 e 5055.", style = T.small)
                    Field("Host", host, { host = it }, keyboard = KeyboardType.Uri)
                    if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth(), color = C.Accent, trackColor = C.Track)
                }
            },
            confirmButton = {
                TextButton(enabled = !scanning, onClick = {
                    scanning = true
                    scope.launch {
                        val found = withContext(Dispatchers.IO) { scanHost(host) }
                        vm.update { st -> found.entries.fold(st) { acc, (t, url) -> acc.with(acc.of(t).copy(url = url)) } }
                        scanning = false; showScan = false
                        toast(if (found.isEmpty()) "Nessun servizio trovato su $host" else "Trovati ${found.size} servizi: ${found.keys.joinToString { it.label }}")
                        if (found.isNotEmpty()) open = found.keys.first()
                    }
                }) { Text("Cerca", color = C.Accent) }
            },
            dismissButton = { TextButton({ showScan = false }, enabled = !scanning) { Text("Annulla", color = C.Text) } },
        )
    }
}

@Composable
private fun ToggleRow(title: String, sub: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = T.body.copy(fontSize = 13.sp))
            Text(sub, style = T.tiny)
        }
        ArrSwitch(value, onChange)
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, secret: Boolean = false, keyboard: KeyboardType = KeyboardType.Text, modifier: Modifier = Modifier.fillMaxWidth()) {
    var reveal by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, modifier, label = { Text(label) }, singleLine = true,
        textStyle = T.body.copy(fontFamily = if (secret || keyboard == KeyboardType.Uri) androidx.compose.ui.text.font.FontFamily.Monospace else T.body.fontFamily),
        visualTransformation = if (secret && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else keyboard, autoCorrectEnabled = false),
        trailingIcon = if (secret) ({
            IconButton({ reveal = !reveal }) { Icon(if (reveal) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, "Mostra", tint = C.Muted) }
        }) else null,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = C.Field, unfocusedContainerColor = C.Field, focusedBorderColor = C.Accent, unfocusedBorderColor = C.Border2,
            focusedLabelColor = C.Accent, unfocusedLabelColor = C.Muted, cursorColor = C.Accent,
        ),
    )
}

@Composable
private fun ServiceCard(vm: AppViewModel, saved: ServiceConfig, expanded: Boolean, onToggle: () -> Unit) {
    val t = saved.type
    var draft by remember(saved) { mutableStateOf(saved) }
    var result by remember { mutableStateOf<ServiceStatus?>(null) }
    var testing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    val dirty = draft != saved

    Panel(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ServiceBadge(t, 36.dp)
            Column(Modifier.weight(1f)) {
                Text(t.label, style = T.bodyStrong)
                Text(when { saved.configured -> saved.base; saved.base.isNotBlank() -> "${saved.base} · manca API key"; else -> "Non configurato" }, style = T.small, maxLines = 1)
            }
            Dot(when { result?.ok == true -> C.Ok; result != null -> C.Err; saved.configured -> C.Muted; else -> C.Border2 }, 9.dp)
            Icon(Icons.Rounded.ExpandMore, null, tint = C.Muted, modifier = Modifier.rotate(if (expanded) 180f else 0f))
        }
        if (expanded) {
            HorizontalDivider(color = C.Divider)
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("URL", draft.url, { draft = draft.copy(url = it.trim()) }, keyboard = KeyboardType.Uri)
                Text("Es. http://192.168.1.50:${t.defaultPort} (aggiungi il percorso se usi un URL base, es. /${t.label.lowercase()})", style = T.tiny.copy(color = C.Dim))
                if (t.usesLogin) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Field("Utente", draft.user, { draft = draft.copy(user = it) }, modifier = Modifier.weight(1f))
                        Field("Password", draft.pass, { draft = draft.copy(pass = it) }, secret = true, modifier = Modifier.weight(1f))
                    }
                    Text("Se hai abilitato 'Salta autenticazione per client in LAN' puoi lasciarli vuoti.", style = T.tiny.copy(color = C.Dim))
                } else {
                    Field("API key", draft.apiKey, { draft = draft.copy(apiKey = it.trim()) }, secret = true)
                    Text(t.keyHint, style = T.tiny.copy(color = C.Dim))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Ignora certificato self-signed", style = T.body.copy(fontSize = 13.sp, color = C.Text2), modifier = Modifier.weight(1f))
                    ArrSwitch(draft.insecure) { draft = draft.copy(insecure = it) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PrimaryButton(if (testing) "Verifica…" else "Testa e salva", {
                        testing = true
                        scope.launch {
                            val r = vm.services.check(t, draft)
                            result = r
                            testing = false
                            if (r.ok && draft != saved) { vm.update { it.with(draft) }; toast("${t.label} connesso e salvato") }
                        }
                    }, Modifier.height(44.dp), enabled = !testing && draft.configured)
                    PrimaryButton("Salva", {
                        vm.update { it.with(draft) }
                        toast("${t.label} salvato")
                    }, Modifier.height(44.dp), enabled = dirty, color = C.Ok, fg = Color(0xFF06140D))
                    if (saved.configured) IconBtn(Icons.Rounded.Delete, "Rimuovi", {
                        vm.update { it.with(ServiceConfig(t)) }; result = null; toast("${t.label} rimosso")
                    }, bg = C.Surface2, tint = C.Err, shapeRadius = 12.dp)
                }
                result?.let { r ->
                    Text(
                        if (r.ok) "Connesso · ${r.version} · ${r.pingMs} ms" else (r.error ?: "Errore"),
                        color = if (r.ok) C.Ok else C.Err, fontSize = 12.sp, style = T.bodyStrong,
                    )
                }
            }
        }
    }
}

@Composable
private fun TvCard(vm: AppViewModel) {
    val s = vm.settings
    var host by remember(s.tvHost) { mutableStateOf(s.tvHost) }
    var mac by remember(s.tvMac) { mutableStateOf(s.tvMac) }
    var busy by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
        Text("TV del salotto", style = T.h3)
        Panel(Modifier.fillMaxWidth(), gap = 12.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(C.InfoBg), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Tv, null, tint = C.Accent, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text("LG webOS · \"Guarda in salotto\"", style = T.bodyStrong)
                    Text(
                        when { !s.tvConfigured -> "Non configurata"; s.tvKey.isBlank() -> "${s.tvHost} · da associare"; else -> "${s.tvHost} · associata" },
                        style = T.small,
                    )
                }
                Dot(when { s.tvKey.isNotBlank() -> C.Ok; s.tvConfigured -> C.Warn; else -> C.Border2 }, 9.dp)
            }
            Field("IP della TV", host, { host = it.trim() }, keyboard = KeyboardType.Uri)
            Field("Indirizzo MAC (per accenderla)", mac, { mac = it.trim() }, keyboard = KeyboardType.Uri)
            Text("App da aprire", style = T.small)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("auto" to "Automatica", "plex" to "Plex", "jellyfin" to "Jellyfin").forEach { (k, l) ->
                    Chip(l, s.tvApp == k) { vm.update { it.copy(tvApp = k) } }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton(busy ?: if (s.tvKey.isBlank()) "Salva e associa" else "Salva e prova", {
                    vm.update { it.copy(tvHost = host, tvMac = mac, tvKey = if (host != s.tvHost) "" else it.tvKey) }
                    val key = if (host != s.tvHost) null else s.tvKey.ifBlank { null }
                    busy = if (key == null) "Accetta sulla TV…" else "Collego…"
                    scope.launch {
                        runCatching {
                            LgTv.session(host, key, { k -> vm.update { it.copy(tvKey = k) } }) { toast("Arr Control collegato") }
                        }.onSuccess { toast("TV associata") }.onFailure { toast(friendlyError(it)) }
                        busy = null
                    }
                }, Modifier.weight(1f).height(44.dp), enabled = busy == null && host.isNotBlank())
                if (s.tvConfigured) IconBtn(Icons.Rounded.Delete, "Rimuovi", {
                    vm.update { it.copy(tvHost = "", tvMac = "", tvKey = "") }; toast("TV rimossa")
                }, bg = C.Surface2, tint = C.Err, shapeRadius = 12.dp)
            }
            Text("La prima volta sulla TV compare una richiesta da accettare. Per accenderla dal telefono abilita sulla TV: Impostazioni › Generali › Dispositivi › \"Accendi tramite Wi-Fi\".", style = T.tiny.copy(color = C.Dim))
        }
    }
}
