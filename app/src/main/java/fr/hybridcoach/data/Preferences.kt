package fr.hybridcoach.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import fr.hybridcoach.domain.*
import fr.hybridcoach.coach.CoachMemory
import java.time.DayOfWeek
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString

private val Context.preferences by preferencesDataStore("athlete")

class AthletePreferences(private val context: Context) {
    private val profileKey = stringPreferencesKey("profile")
    private val coachLongDay = stringPreferencesKey("coachLongDay")
    val preferredLongRunDay = context.preferences.data.map { values ->
        DayOfWeek.entries.find { it.name == values[coachLongDay] }
    }

    suspend fun rememberLongRunDay(day: DayOfWeek?) {
        context.preferences.edit {
            if (day == null) it.remove(coachLongDay) else it[coachLongDay] = day.name
        }
    }

    private val coachMemoryKey = stringPreferencesKey("coachMemories")

    internal val coachMemories = context.preferences.data.map {
        it[coachMemoryKey]?.let { raw -> codec.decodeFromString<List<CoachMemory>>(raw) }.orEmpty()
    }

    internal suspend fun updateCoachMemories(change: (List<CoachMemory>) -> List<CoachMemory>) {
        context.preferences.edit {
            val current = it[coachMemoryKey]?.let { raw -> codec.decodeFromString<List<CoachMemory>>(raw) }.orEmpty()
            val next = change(current)
            require(next.size <= 100) { "La mémoire est pleine. Effacez un souvenir avant d’en ajouter un." }
            it[coachMemoryKey] = codec.encodeToString(next)
        }
    }

    private val coachDraftKey = stringPreferencesKey("coachConversationDraft")
    internal val coachConversationDraft = context.preferences.data.map {
        it[coachDraftKey]?.let { raw -> codec.decodeFromString<fr.hybridcoach.coach.CoachDraft>(raw) }
    }
    internal suspend fun saveCoachConversationDraft(draft: fr.hybridcoach.coach.CoachDraft?) {
        context.preferences.edit {
            if (draft == null) it.remove(coachDraftKey) else it[coachDraftKey] = codec.encodeToString(draft)
        }
    }

    private val themeKey = stringPreferencesKey("theme")
    val profile =
        context.preferences.data.map {
            it[profileKey]?.let { raw -> codec.decodeFromString<AthleteProfile>(raw) }
                ?: AthleteProfile()
        }
    val theme = context.preferences.data.map { it[themeKey] ?: "dark" }

    suspend fun save(profile: AthleteProfile, theme: String) {
        listOf(
                profile.vma,
                profile.maxHr,
                profile.pace5,
                profile.pace10,
                profile.threshold,
                profile.half,
                profile.marathon,
            )
            .forEach { value ->
                require(value.isBlank() || value.decimal()?.let { it > 0 } == true) {
                    "Les références doivent être des nombres positifs."
                }
            }
        require(profile.maxHr.isBlank() || profile.maxHr.decimal()!! <= 300)
        require(parseZones(profile.hrZones).values.all { it.second <= 300 }) {
            "Une zone FC dépasse 300 bpm."
        }
        parseZones(profile.paceZones)
        context.preferences.edit {
            it[profileKey] = codec.encodeToString(profile)
            it[themeKey] = theme
        }
    }
}
