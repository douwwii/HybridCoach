package fr.hybridcoach.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.*
import fr.hybridcoach.*
import fr.hybridcoach.backup.*
import fr.hybridcoach.data.*
import fr.hybridcoach.coach.*
import java.net.UnknownHostException
import java.time.LocalDate
import fr.hybridcoach.domain.*
import fr.hybridcoach.garmin.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class CoachViewModel(application: Application) : AndroidViewModel(application) {
    val repo = (application as CoachApplication).repository
    val preferences = AthletePreferences(application, repo.db)
    private val dataOperations = Mutex()
    private var dataGeneration = 0L
    private val backupService = BackupService(application, repo.db, preferences)
    val backupBusy = MutableStateFlow(false)
    val backupError = MutableStateFlow<String?>(null)
    val backupMessage = MutableStateFlow<String?>(null)
    val backupPreview = MutableStateFlow<BackupDocument?>(null)
    val backupHasRecovery = MutableStateFlow(backupService.hasRecovery())

    private fun backupOperation(block: suspend () -> Unit) {
        if (backupBusy.value) return
        backupBusy.value = true
        backupError.value = null
        backupMessage.value = null
        action {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                backupError.value =
                    when (e) {
                        is kotlinx.serialization.SerializationException ->
                            "Le contenu de la sauvegarde est invalide. Aucune restauration effectuée."
                        else -> e.localizedMessage ?: "Opération de sauvegarde impossible."
                    }
            } finally {
                backupHasRecovery.value = backupService.hasRecovery()
                backupBusy.value = false
            }
        }
    }

    fun exportBackup(uri: Uri, previous: Boolean = false) = backupOperation {
        if (previous) backupService.exportRecovery(uri) else backupService.export(uri)
        backupMessage.value =
            if (previous)
                "Le carnet précédent a été exporté. Vous pouvez sélectionner ce JSON pour le restaurer."
            else
                "Sauvegarde JSON complète enregistrée. Vous pouvez la transférer sur votre autre téléphone."
    }

    fun previewBackup(uri: Uri) {
        if (backupBusy.value) return
        backupPreview.value = null
        backupOperation { backupPreview.value = backupService.preview(uri) }
    }

    fun dismissBackupPreview() {
        if (!backupBusy.value) backupPreview.value = null
    }

    fun restoreBackup() {
        val document = backupPreview.value ?: return
        backupOperation {
            backupService.restore(document)
            dataGeneration++
            resetCoachConversation()
            try {
                preferences.saveCoachConversationDraft(null)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error.value = "Le carnet est restauré, mais le brouillon du coach n’a pas pu être effacé."
            }
            // Alarm registrations belong to the device, while recorded times belong to the carnet.
            val alarmsRestored =
                runCatching {
                        withContext(Dispatchers.Main) {
                            RestAlarm.cancelAll(getApplication())
                            document.data.workouts
                                .filter { it.status == Status.ACTIVE }
                                .forEach { w ->
                                    val result =
                                        document.data.results
                                            .find { it.workoutId == w.id }
                                            ?.let { parseResult(it.payload) }
                                    RestAlarm.schedule(getApplication(), w.id, result?.restUntil)
                                }
                        }
                    }
                    .isSuccess
            backupPreview.value = null
            backupMessage.value =
                "Restauration terminée : ${document.data.workouts.size} séance${if (document.data.workouts.size == 1) "" else "s"}. Le carnet précédent reste exportable ci-dessous. Reconnectez Garmin sur votre nouveau téléphone." +
                    if (alarmsRestored) ""
                    else " Ouvrez les séances en cours pour relancer les alertes de repos."
        }
    }

    private val garminSettings = GarminSecureSettings(application)
    val garminConnection = MutableStateFlow(GarminConnection())
    val garminBusy = MutableStateFlow(false)
    val garminError = MutableStateFlow<String?>(null)
    val garminConfigured = MutableStateFlow(false)
    private var personalClient: GarminPersonalClient? = null
    private var personalClientKey: String? = null

    private fun garminOperation(block: suspend () -> Unit) {
        if (garminBusy.value) return
        garminBusy.value = true
        garminError.value = null
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (
                    e is GarminGatewayException &&
                        e.code in setOf("AUTH_REQUIRED", "ACCOUNT_CHANGED")
                ) {
                    personalClient?.clearToken()
                    garminConnection.value = GarminConnection()
                }
                garminError.value = e.localizedMessage ?: "Synchronisation Garmin impossible."
            } finally {
                garminBusy.value = false
            }
        }
    }

    private fun garminClient(key: String): GarminPersonalClient {
        if (personalClientKey != key) {
            personalClient?.clearToken()
            personalClient = GarminPersonalClient(key)
            personalClientKey = key
        }
        return requireNotNull(personalClient)
    }

    fun refreshGarmin() = garminOperation {
        val settings = withContext(Dispatchers.IO) { garminSettings.read() }
        garminConfigured.value = settings.apiKey.isNotBlank()
        if (settings.apiKey.isBlank()) {
            garminConnection.value = GarminConnection()
        } else {
            val verified = garminClient(settings.apiKey).connect()
            if (
                settings.profileHash != verified.profileHash ||
                    settings.accountId != null &&
                        verified.accountId != null &&
                        settings.accountId != verified.accountId
            ) {
                throw GarminGatewayException(
                    "ACCOUNT_CHANGED",
                    "Le compte Garmin a changé. Enregistrez à nouveau votre clé personnelle.",
                )
            }
            val updated = verified.copy(accountId = verified.accountId ?: settings.accountId)
            withContext(Dispatchers.IO) { garminSettings.save(updated) }
            garminConnection.value = GarminConnection(true, updated.accountId)
        }
    }

    fun connectGarmin(key: String) = garminOperation {
        val trimmed = key.trim()
        validatePersonalKey(trimmed)
        val client = GarminPersonalClient(trimmed)
        val verified = client.connect()
        val previous =
            runCatching { withContext(Dispatchers.IO) { garminSettings.read() } }
                .getOrDefault(GarminPersonalSettings())
        val updated = verified.preserveAccountFrom(previous)
        withContext(Dispatchers.IO) { garminSettings.save(updated) }
        personalClient?.clearToken()
        personalClient = client
        personalClientKey = trimmed
        garminConfigured.value = true
        garminConnection.value = GarminConnection(true, updated.accountId)
        notice("Clé personnelle Garmin connectée. Vous pouvez synchroniser vos activités.")
    }

    fun disconnectGarmin() = garminOperation {
        withContext(Dispatchers.IO) { garminSettings.clear() }
        personalClient?.clearToken()
        personalClient = null
        personalClientKey = null
        garminConfigured.value = false
        garminConnection.value = GarminConnection()
    }

    fun syncGarmin() = garminOperation {
        val settings = withContext(Dispatchers.IO) { garminSettings.read() }
        val (generation, known) = dataOperations.withLock { dataGeneration to repo.dao.allGarmin() }
        // Network downloads must not block local result entry or backup creation.
        val download = garminClient(settings.apiKey).fetchActivities(settings, known)
        dataOperations.withLock {
            require(generation == dataGeneration) {
                "Le carnet a été restauré pendant la synchronisation. Relancez la synchronisation Garmin."
            }
            val account = download.accountId
            if (account == null) {
                notice("Garmin : aucune activité disponible pour ce compte.")
            } else {
                val revision = (repo.dao.syncForAccount(account)?.revision ?: 0L) + 1
                val snapshot =
                    GarminSnapshot(account, revision, download.activities, download.deletedIds)
                val changed = GarminImporter(repo.db).importPersonal(snapshot)
                if (settings.accountId != account)
                    withContext(Dispatchers.IO) {
                        garminSettings.save(settings.copy(accountId = account))
                    }
                garminConnection.value = GarminConnection(true, account)
                notice("Garmin : $changed activités nouvelles, modifiées ou supprimées")
            }
        }
    }

    val error = MutableStateFlow<String?>(null)
    val pending = MutableStateFlow(0)
    val notices = MutableSharedFlow<String>(extraBufferCapacity = 4)

    fun notice(message: String) {
        notices.tryEmit(message)
    }

    val loadError = MutableStateFlow<String?>(null)
    private val loadRequest = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state = loadRequest
        .flatMapLatest {
            repo.state
                .onEach { loadError.value = null }
                .catch {
                    val message = it.localizedMessage?.takeIf(String::isNotBlank)
                        ?: "Le carnet n’a pas pu être lu."
                    loadError.value = message
                }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, CoachState())

    fun retryLoading() {
        loadError.value = null
        loadRequest.update { it + 1 }
    }

    val profile =
        preferences.profile
            .catch { error.value = "Profil illisible : ${it.localizedMessage}" }
            .stateIn(viewModelScope, SharingStarted.Eagerly, AthleteProfile())
    val theme =
        preferences.theme
            .catch { error.value = "Préférences illisibles : ${it.localizedMessage}" }
            .stateIn(viewModelScope, SharingStarted.Eagerly, "dark")
    private val operations = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        viewModelScope.launch {
            for (operation in operations) {
                try {
                    dataOperations.withLock { operation() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error.value = e.localizedMessage ?: "La sauvegarde a échoué. Réessayez."
                } finally {
                    pending.value -= 1
                }
            }
        }
        action {
            preferences.ensureInitialized()
            repo.seed()
        }
    }

    fun action(block: suspend () -> Unit) {
        pending.value += 1
        operations.trySend(block)
    }

    private val chatGptSignIn = ChatGptSignIn(application)
    internal val chatGptAccount = MutableStateFlow<ChatGptAccount?>(null)
    internal val coachConnecting = MutableStateFlow(false)

    internal fun connectChatGpt(open: (android.net.Uri) -> Unit) {
        if (!coachConnecting.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                chatGptAccount.value = chatGptSignIn.signIn(
                    onCallbackFinished = { ChatGptCallbackService.stop(app) },
                ) { uri ->
                    withContext(Dispatchers.Main) {
                        ChatGptCallbackService.start(app)
                        open(uri)
                    }
                }
                error.compareAndSet(chatGptUsageLimitMessage, null)
                coachConnection.value = null
                resetCoachConversation()
            } catch (e: CancellationException) {
                throw e
            } catch (_: UnknownHostException) {
                error.value = "HybridCoach n’a pas pu joindre OpenAI. Vérifiez l’accès réseau de l’application."
            } catch (_: Exception) {
                error.value = "Connexion ChatGPT interrompue. Vérifiez le compte, le forfait et l’autorisation dans le navigateur."
            } finally {
                coachConnecting.value = false
            }
        }
    }

    internal fun disconnectChatGpt() {
        val account = chatGptAccount.value
        chatGptAccount.value = null
        resetCoachConversation()
        viewModelScope.launch(Dispatchers.IO) {
            if (account == null) {
                chatGptSignIn.forgetRegistration()
            } else {
                try {
                    chatGptSignIn.revoke(account)
                } catch (_: Exception) {
                    chatGptSignIn.forgetRegistration()
                    error.value = "Session retirée de l’app. Vous pouvez révoquer l’accès dans les réglages ChatGPT."
                }
            }
        }
    }

    internal val coachConnection = MutableStateFlow<CoachConnection?>(null)
    internal val coachMessages = MutableStateFlow<List<CoachMessage>>(emptyList())
    internal val coachSuggestion = MutableStateFlow<CoachMemoryChange?>(null)
    internal val coachGenerating = MutableStateFlow(false)
    internal val coachUndo = repo.dao.latestCoachUndo()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    internal fun undoLastCoachChange(id: String) = action {
        repo.undoCoachDraft(id)
        notice("Les changements du coach ont été annulés.")
    }

    internal val coachDraft = preferences.coachConversationDraft
        .catch { error.value = "Le brouillon du coach est illisible." }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    internal fun resetCoachConversation() {
        coachMessages.value = emptyList()
        coachSuggestion.value = null
    }

    internal fun sendToCoach(message: String, useMemory: Boolean) {
        val connection = coachConnection.value
        val account = chatGptAccount.value
        if (connection == null && account == null) return
        if (message.isBlank() || !coachGenerating.compareAndSet(false, true)) return
        val history = (coachMessages.value + CoachMessage(true, message.trim().take(4000))).takeLast(12)
        viewModelScope.launch {
            try {
                val (generation, current) = dataOperations.withLock { dataGeneration to state.value }
                val today = LocalDate.now()
                val athlete = profile.value
                val memories = if (useMemory) preferences.coachMemories.first() else emptyList()
                val day = if (useMemory) preferences.preferredLongRunDay.first()?.name else null
                val context = coachContext(today, current, athlete, memories, day)
                val reply = if (account != null) chatGptSignIn.reply(account, context, history)
                    else requestCoach(requireNotNull(connection), context, history)
                dataOperations.withLock {
                    if (generation != dataGeneration) return@withLock
                    val result = runCatching { reply.toDraft(today, current, athlete) }
                    if (result.isSuccess && result.getOrNull() != null) {
                        preferences.saveCoachConversationDraft(result.getOrThrow())
                    }
                    val explanation = if (result.isFailure) {
                        "\n\nL’aperçu a été refusé par la validation du calendrier. Précisez les créneaux ou les séances à modifier."
                    } else ""
                    coachMessages.value = history + CoachMessage(false, reply.answer + explanation)
                    val currentMemory = memories.firstOrNull { it.id == reply.memoryId && it.active(today) }
                    coachSuggestion.value = when {
                        !useMemory || (reply.memoryId != null && currentMemory == null) -> null
                        reply.forgetMemory -> currentMemory?.let { CoachMemoryChange(it, remove = true) }
                        else -> reply.memory?.trim()?.takeIf { it.isNotBlank() }?.let {
                            val expiry = reply.memoryUntil?.let { date ->
                                runCatching { LocalDate.parse(date) }.getOrNull()?.takeIf { dateValue -> dateValue >= today }
                            }
                            val followUp = reply.followUpOn?.let { date ->
                                runCatching { LocalDate.parse(date) }.getOrNull()?.takeIf { value -> value in today..today.plusDays(182) }
                            }
                            if ((reply.memoryUntil != null && expiry == null) || (reply.followUpOn != null && followUp == null)) null
                            else {
                                val entry = currentMemory ?: CoachMemory(text = it.take(500))
                                CoachMemoryChange(entry.copy(text = it.take(500), expires = expiry?.toString(), followUpOn = followUp?.toString()))
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                error.value = if (e is kotlinx.serialization.SerializationException) {
                    "Le fournisseur a renvoyé un format inattendu. Réessayez."
                } else e.message ?: "Réponse du coach invalide."
            } catch (_: Exception) {
                error.value = if (account != null) "La demande à ChatGPT n’a pas abouti. Réessayez."
                else "La passerelle est inaccessible. Vérifiez la connexion et réessayez."
            } finally {
                coachGenerating.value = false
            }
        }
    }

    internal fun applyConversationDraft(draft: CoachDraft) = action {
        val today = LocalDate.now()
        require(!LocalDate.parse(draft.start).isBefore(today)) { "Cet aperçu commence dans le passé. Demandez une mise à jour." }
        val receipt = repo.applyCoachDraft(draft)
        preferences.saveCoachConversationDraft(null)
        notice("${receipt.sessionCount} séance(s) enregistrée(s) dans le calendrier.")
    }

    fun updateResult(id: String, block: (WorkoutResult) -> WorkoutResult) = action {
        repo.mutateResult(id, block)
    }

    fun updateSet(id: String, exercise: StrengthExercise, index: Int, block: (SetLog) -> SetLog) =
        updateResult(id) { r ->
            val old =
                r.sets.find { it.exerciseInstanceId == exercise.id && it.index == index }
                    ?: SetLog(exercise.id, index, load = exercise.load?.toString() ?: "")
            r.copy(
                sets =
                    r.sets.filterNot { it.exerciseInstanceId == exercise.id && it.index == index } +
                        block(old)
            )
        }

    fun checkSet(
        id: String,
        exercise: StrengthExercise,
        index: Int,
        load: String,
        reps: String,
        checked: Boolean,
    ) = action {
        repo.mutateResult(id) { r ->
            val set = SetLog(exercise.id, index, load, reps, checked)
            val next =
                r.copy(
                    sets =
                        r.sets.filterNot {
                            it.exerciseInstanceId == exercise.id && it.index == index
                        } + set
                )
            if (checked)
                validateResult(
                    next.copy(
                        distanceKm = "",
                        durationSeconds = "",
                        averageHr = "",
                        elevation = "",
                        rpe = "",
                        fatigue = "",
                        intervals = emptyList(),
                    )
                )
            next.copy(
                restUntil =
                    if (checked && exercise.restSeconds > 0)
                        System.currentTimeMillis() + exercise.restSeconds * 1000L
                    else r.restUntil
            )
        }
        val r = parseResult(repo.dao.result(id)?.payload)
        RestAlarm.schedule(getApplication(), id, r.restUntil)
    }

    fun rest(id: String, until: Long?) = action {
        repo.mutateResult(id) { it.copy(restUntil = until) }
        RestAlarm.schedule(getApplication(), id, until)
    }

    fun finish(id: String, status: Status, success: () -> Unit) = action {
        repo.finish(id, status)
        RestAlarm.schedule(getApplication(), id, null)
        withContext(Dispatchers.Main) { success() }
    }

    fun saveTemplate(template: WorkoutTemplate, success: () -> Unit) = action {
        require(template.name.isNotBlank())
        validatePlan(parsePlan(template.planJson))
        repo.dao.putTemplate(template)
        withContext(Dispatchers.Main) { success() }
    }
}
