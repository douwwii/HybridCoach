package fr.hybridcoach.ui

import android.app.Application
import androidx.lifecycle.*
import fr.hybridcoach.*
import fr.hybridcoach.data.*
import fr.hybridcoach.coach.*
import java.time.LocalDate
import fr.hybridcoach.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

class CoachViewModel(application: Application) : AndroidViewModel(application) {
    val repo = (application as CoachApplication).repository
    val preferences = AthletePreferences(application)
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
                    operation()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error.value = e.localizedMessage ?: "La sauvegarde a échoué. Réessayez."
                } finally {
                    pending.value -= 1
                }
            }
        }
        action { repo.seed() }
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
                chatGptAccount.value = chatGptSignIn.signIn { uri -> withContext(Dispatchers.Main) { open(uri) } }
                coachConnection.value = null
                resetCoachConversation()
            } catch (e: CancellationException) {
                throw e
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
                val today = LocalDate.now()
                val current = state.value
                val athlete = profile.value
                val memories = if (useMemory) preferences.coachMemories.first() else emptyList()
                val day = if (useMemory) preferences.preferredLongRunDay.first()?.name else null
                val context = coachContext(today, current, athlete, memories, day)
                val reply = if (account != null) chatGptSignIn.reply(account, context, history)
                    else requestCoach(requireNotNull(connection), context, history)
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                error.value = if (e is kotlinx.serialization.SerializationException) {
                    "Le fournisseur a renvoyé un format inattendu. Réessayez."
                } else e.message ?: "Réponse du coach invalide."
            } catch (_: Exception) {
                error.value = "La passerelle est inaccessible. Vérifiez la connexion et réessayez."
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
