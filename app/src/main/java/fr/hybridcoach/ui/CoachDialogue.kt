package fr.hybridcoach.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.hybridcoach.coach.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import fr.hybridcoach.domain.SportMath
import fr.hybridcoach.domain.parsePlan
import java.time.LocalDate

@Composable
internal fun CoachDialogue(vm: CoachViewModel, useMemory: Boolean, openCalendar: () -> Unit) {
    val context = LocalContext.current
    val account by vm.chatGptAccount.collectAsStateWithLifecycle()
    val connecting by vm.coachConnecting.collectAsStateWithLifecycle()
    val connection by vm.coachConnection.collectAsStateWithLifecycle()
    val generating by vm.coachGenerating.collectAsStateWithLifecycle()
    val coachError by vm.error.collectAsStateWithLifecycle()
    val chatGptLimitReached = account != null && coachError == chatGptUsageLimitMessage
    val memories by vm.preferences.coachMemories.collectAsStateWithLifecycle(initialValue = emptyList())
    val state by vm.state.collectAsStateWithLifecycle()
    val messages by vm.coachMessages.collectAsStateWithLifecycle()
    val undo by vm.coachUndo.collectAsStateWithLifecycle()
    var confirmUndo by remember { mutableStateOf(false) }
    val draft by vm.coachDraft.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val suggestion by vm.coachSuggestion.collectAsStateWithLifecycle()
    var settings by rememberSaveable { mutableStateOf(false) }
    var question by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(messages) {
        if (messages.lastOrNull()?.user == false && messages.dropLast(1).lastOrNull()?.text == question.trim()) {
            question = ""
        }
    }

    if ((connection == null && account == null) || settings) {
        Button(enabled = !connecting && account == null, onClick = {
            settings = false
            vm.connectChatGpt { uri ->
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri))
            }
        }) { Text(if (connecting) "Autorisation dans le navigateur…" else "Continuer avec ChatGPT") }
        Text("Utilise le forfait ChatGPT si votre compte et votre application sont éligibles.")
        if (!connecting) TextButton(onClick = { vm.disconnectChatGpt() }) {
            Text("Oublier la connexion ChatGPT")
        }
        CoachConnectionForm(connection) { next ->
            if (next != null && account != null) vm.disconnectChatGpt()
            vm.coachConnection.value = next
            vm.resetCoachConversation()
            settings = false
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Connecté · ${account?.label ?: connection?.provider?.name}", Modifier.weight(1f))
            TextButton(enabled = !generating, onClick = { settings = true }) { Text("Connexion") }
        }
        connection?.takeIf { it.provider == CoachProvider.ClaudeConsole }?.let {
            ClaudeConsoleControls(it, generating)
        }
        if (useMemory) {
            val today = LocalDate.now()
            memories.filter { memory ->
                memory.active(today) && memory.followUpOn?.let { LocalDate.parse(it) <= today } == true
            }.take(3).forEach { memory ->
                Text("À revoir ensemble · ${memory.text}")
                Row {
                    TextButton(enabled = !generating, onClick = {
                        question = "Faisons le point sur ce suivi : ${memory.text}"
                    }) { Text("En parler") }
                    TextButton(enabled = pending == 0 && !generating, onClick = {
                        vm.resetCoachConversation()
                        vm.action { vm.preferences.updateCoachMemories { it.filterNot { entry -> entry.id == memory.id } } }
                    }) { Text("Clore le suivi") }
                }
            }
        }
        messages.forEach { message ->
            PistePanel(color = if (message.user) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceContainerLow) {
                val ink = if (message.user) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurface
                Text(if (message.user) "Vous" else "Mon coach", color = ink, style = MaterialTheme.typography.labelLarge)
                Text(message.text, color = ink)
            }
        }
        OutlinedTextField(
            value = question, onValueChange = { question = it.take(4000) },
            label = { Text("Écrire au coach") }, modifier = Modifier.fillMaxWidth(),
            minLines = 2,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !generating && !chatGptLimitReached && question.isNotBlank(), onClick = {
                vm.sendToCoach(question, useMemory)
            }) { Text(if (generating) "Génération…" else "Envoyer") }
            TextButton(enabled = !generating, onClick = {
                vm.resetCoachConversation()
                question = ""
            }) { Text("Nouvelle discussion") }
        }
        if (chatGptLimitReached) {
            TextButton(onClick = {
                val usage = android.net.Uri.parse("https://chatgpt.com/settings/usage")
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, usage))
                vm.error.compareAndSet(chatGptUsageLimitMessage, null)
            }) { Text("Voir l’utilisation dans ChatGPT") }
        }
        if (generating) LinearProgressIndicator(Modifier.fillMaxWidth())
        suggestion?.takeIf { useMemory }?.let { change ->
            val entry = change.entry
            Text(when {
                change.remove -> "Souvenir à oublier · ${entry.text}"
                entry.followUpOn != null -> "Suivi proposé le ${entry.followUpOn} · ${entry.text}"
                else -> "Souvenir proposé · ${entry.text}"
            })
            entry.expires?.let { Text("Jusqu’au $it") }
            Row {
                TextButton(enabled = !generating && pending == 0, onClick = {
                    vm.action {
                        vm.preferences.updateCoachMemories { old ->
                            val retained = old.filterNot { it.id == entry.id }
                            if (change.remove) retained else retained + entry
                        }
                        if (change.remove || memories.any { it.id == entry.id }) vm.resetCoachConversation()
                        vm.coachSuggestion.value = null
                    }
                }) { Text(if (change.remove) "Confirmer l’oubli" else "Enregistrer ce souvenir") }
                TextButton(onClick = { vm.coachSuggestion.value = null }) { Text("Ignorer") }
            }
        }
    }
    draft?.let {
        HorizontalDivider()
        Text(it.preparation?.name ?: "Aperçu des changements", style = MaterialTheme.typography.titleMedium)
        it.phases.forEach { phase -> Text("${phase.name} · ${phase.start} au ${phase.end}") }
        (it.sessions.map { session -> "Ajouter" to session } + it.edits.map { session -> "Modifier" to session })
            .sortedBy { (_, session) -> session.date }
            .forEach { (action, session) ->
                val seconds = SportMath.plannedSeconds(parsePlan(session.planJson).running)
                val before = state.workouts.firstOrNull { old -> old.id == session.id }
                Text("$action · ${session.date} · ${session.name}")
                if (before != null) Text("Avant · ${before.date} · ${before.name}")
                if (seconds > 0) Text("Durée calculable · ${SportMath.durationLabel(seconds.toLong())}")
                if (session.description.isNotBlank()) Text(session.description)
            }
        Button(enabled = !generating && pending == 0, onClick = { vm.applyConversationDraft(it) }) {
            Text("Appliquer au calendrier")
        }
        TextButton(enabled = !generating && pending == 0, onClick = {
            vm.action { vm.preferences.saveCoachConversationDraft(null) }
        }) { Text("Retirer l’aperçu") }
    }
    undo?.let { change ->
        TextButton(enabled = pending == 0, onClick = { confirmUndo = true }) {
            Text("Annuler le dernier ajout ou ajustement")
        }
        if (confirmUndo) AlertDialog(
            onDismissRequest = { confirmUndo = false },
            title = { Text("Annuler les changements du coach ?") },
            text = { Text("Les séances concernées seront remises dans leur état précédent si elles sont encore intactes.") },
            confirmButton = {
                TextButton(onClick = { confirmUndo = false; vm.undoLastCoachChange(change.id) }) {
                    Text("Confirmer l’annulation")
                }
            },
            dismissButton = { TextButton(onClick = { confirmUndo = false }) { Text("Conserver") } },
        )
    }
    TextButton(onClick = openCalendar) { Text("Ouvrir le calendrier") }
}

@Composable
private fun ClaudeConsoleControls(connection: CoachConnection, generating: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var status by remember(connection) { mutableStateOf("") }

    fun run(action: String) {
        working = true
        scope.launch {
            try {
                val response = claudeBillingRequest(connection, action)
                if (action == "start") {
                    val url = android.net.Uri.parse(requireNotNull(response["approvalUrl"]?.jsonPrimitive?.contentOrNull))
                    require(url.scheme == "https" && url.host == "auth.claude.com")
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, url))
                    status = "Après l’approbation, revenez ici et vérifiez la liaison."
                } else {
                    status = if (response["linked"]?.jsonPrimitive?.content == "true") {
                        "Organisation Claude Console associée."
                    } else "Liaison locale inactive."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status = "Liaison Claude Console indisponible sur cette passerelle."
            } finally {
                working = false
            }
        }
    }

    Text("Les appels seront facturés à l’organisation Claude Console que vous associez.")
    TextButton(enabled = !working && !generating, onClick = { run("start") }) { Text("Associer Claude Console") }
    TextButton(enabled = !working && !generating, onClick = { run("status") }) { Text("Vérifier la liaison") }
    TextButton(enabled = !working && !generating, onClick = { run("forget") }) { Text("Désactiver sur cette passerelle") }
    if (status.isNotBlank()) Text(status)
}

@Composable
private fun CoachConnectionForm(current: CoachConnection?, configure: (CoachConnection?) -> Unit) {
    var url by rememberSaveable { mutableStateOf(current?.endpoint.orEmpty()) }
    var token by remember { mutableStateOf("") }
    var provider by rememberSaveable { mutableStateOf(current?.provider ?: CoachProvider.OpenAI) }
    var error by remember { mutableStateOf(false) }
    Text("Connecter une passerelle HybridCoach", style = MaterialTheme.typography.titleMedium)
    Text("Les demandes et le contexte sportif utile sont transmis à la passerelle et au fournisseur choisi. Les appels utilisent le compte API configuré sur la passerelle.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CoachProvider.entries.forEach {
            FilterChip(selected = provider == it, onClick = { provider = it }, label = { Text(it.label) })
        }
    }
    OutlinedTextField(url, { url = it.take(300) }, label = { Text("Adresse HTTPS") }, singleLine = true)
    OutlinedTextField(token, { token = it.take(256) }, label = { Text("Jeton de la passerelle") },
        singleLine = true, visualTransformation = PasswordVisualTransformation())
    Button(onClick = {
        val next = CoachConnection(url, token.ifBlank { current?.token.orEmpty() }
            .takeIf { token.isNotBlank() || url == current?.endpoint }.orEmpty(), provider)
        error = runCatching { next.url() }.isFailure
        if (!error) configure(next)
    }) { Text("Utiliser cette connexion") }
    if (error) Text("Vérifiez l’adresse HTTPS et le jeton.")
    if (current != null) TextButton(onClick = { configure(null); token = ""; url = "" }) { Text("Déconnecter") }
}

@Composable
internal fun CoachMemoryList(vm: CoachViewModel) {
    val memories by vm.preferences.coachMemories.collectAsStateWithLifecycle(initialValue = emptyList())
    val generating by vm.coachGenerating.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var text by rememberSaveable { mutableStateOf("") }
    var end by rememberSaveable { mutableStateOf("") }
    val expiry = runCatching { LocalDate.parse(end) }.getOrNull()
    val enabled = !generating && pending == 0

    Text("Souvenirs du coach", style = MaterialTheme.typography.titleMedium)
    memories.forEach { memory ->
        Text(memory.text)
        Text(memory.followUpOn?.let { "Suivi le $it" } ?: memory.expires?.let { "Jusqu’au $it" } ?: "Préférence durable")
        Row {
            TextButton(enabled = enabled, onClick = {
                editing = memory.id
                text = memory.text
                end = memory.expires.orEmpty()
            }) { Text("Modifier") }
            TextButton(enabled = enabled, onClick = {
                vm.resetCoachConversation()
                vm.action { vm.preferences.updateCoachMemories { it.filterNot { item -> item.id == memory.id } } }
            }) { Text("Oublier") }
        }
    }
    OutlinedTextField(text, { text = it.take(500) }, label = { Text("Préférence ou événement") })
    OutlinedTextField(end, { end = it.take(10) }, label = { Text("Fin facultative · AAAA-MM-JJ") }, singleLine = true)
    Button(enabled = enabled && text.isNotBlank() && (end.isBlank() || expiry != null), onClick = {
        val oldMemory = memories.firstOrNull { it.id == editing }
        val memory = oldMemory?.copy(text = text.trim(), expires = expiry?.toString())
            ?: CoachMemory(text = text.trim(), expires = expiry?.toString())
        vm.resetCoachConversation()
        vm.action { vm.preferences.updateCoachMemories { old -> old.filterNot { it.id == memory.id } + memory } }
        editing = null
        text = ""
        end = ""
    }) { Text(if (editing == null) "Enregistrer un souvenir" else "Enregistrer la correction") }
}
