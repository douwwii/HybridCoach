package fr.hybridcoach.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import fr.hybridcoach.data.CoachState
import java.time.LocalDate

private data class Destination(val route: String, val label: String, val icon: ImageVector)

private val today = Destination("today", "Aujourd’hui", Icons.Default.Home)
private val calendar = Destination("calendar", "Calendrier", Icons.Default.CalendarMonth)
private val preparations = Destination("preparations", "Prépas", Icons.Default.Flag)
private val history = Destination("history", "Historique", Icons.Default.History)
private val progress = Destination("progress", "Progression", Icons.Default.Insights)
private val coach = Destination("coach", "Mon coach", Icons.Default.AutoAwesome)
private val templates = Destination("templates", "Modèles de séances", Icons.Default.CollectionsBookmark)
private val exercises = Destination("exercises", "Bibliothèque d’exercices", Icons.Default.FitnessCenter)
private val profile = Destination("profile", "Profil et réglages", Icons.Default.Tune)
private val bottomDestinations = listOf(today, calendar, preparations, coach)
private val railDestinations = listOf(today, calendar, preparations, history, progress, coach)
private val moreDestinations = listOf(history, progress, templates, exercises, profile)
private val railsAndMenu = railDestinations + listOf(templates, exercises, profile)

@Composable
fun HybridApp(vm: CoachViewModel) {
    val theme by vm.theme.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val loadError by vm.loadError.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val backupBusy by vm.backupBusy.collectAsStateWithLifecycle()
    val bannerError = error ?: loadError.takeIf { state.loaded }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { vm.notices.collect { snackbar.showSnackbar(it) } }
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: "today"
    val section = route.substringBefore('?').substringBefore('/')
    val coachFromDetail = route == "coach" && nav.previousBackStackEntry?.destination?.route == "preparation/{id}"
    val root = routeIsSection(route) && !coachFromDetail
    val ready = entry != null
    val navigate: (Destination) -> Unit = { destination ->
        if (route.substringBefore('?') != destination.route) {
            if (destination in railDestinations) {
                nav.navigate(destination.route) {
                    popUpTo("today") { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            } else nav.navigate(destination.route) { launchSingleTop = true }
        }
    }
    val add = { nav.navigate("editor/new?date=${LocalDate.now()}&template=&prep=") }
    HybridTheme(theme) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 740.dp
            val showRail = ready && wide
            val wideLabels = maxWidth >= 1030.dp
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    if (ready && !wide && root) {
                        NavigationBar(
                            modifier = Modifier.heightIn(min = 60.dp),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            bottomDestinations.forEach { destination ->
                                NavigationBarItem(
                                    selected = section == destination.route,
                                    onClick = { navigate(destination) },
                                    icon = { Icon(destination.icon, if (destination == coach) destination.label else null) },
                                    label = {
                                        Text(destination.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp))
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                )
                            }
                        }
                    }
                },
            ) { inset ->
                Row(Modifier.fillMaxSize().padding(inset)) {
                    if (showRail) {
                        PisteNavigationRail(section, wideLabels = wideLabels, navigate = navigate)
                        VerticalDivider()
                    }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        PisteTopBar(
                            route = route, root = root, ready = ready, wide = showRail,
                            back = { if (!backupBusy) nav.popBackStack() }, add = add, navigate = navigate,
                            backEnabled = !backupBusy,
                            openCoach = { nav.navigate("coach") },
                        )
                        AnimatedVisibility(bannerError != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                            bannerError?.let { message ->
                                Surface(
                                    Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                ) {
                                    Row(
                                        Modifier.padding(start = 16.dp, end = 5.dp).heightIn(min = 52.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.Default.ErrorOutline, null)
                                        Text(message, Modifier.weight(1f).padding(10.dp))
                                        if (error == null) {
                                            TextButton(onClick = vm::retryLoading) { Text("Réessayer") }
                                        } else {
                                            IconButton(onClick = { vm.error.value = null }) { Icon(Icons.Default.Close, "Fermer") }
                                        }
                                    }
                                }
                            }
                        }
                        if (pending > 0) {
                            LinearProgressIndicator(
                                Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        } else Spacer(Modifier.height(4.dp))
                        SnackbarHost(snackbar, Modifier.fillMaxWidth().padding(horizontal = 12.dp)) { data ->
                            Snackbar(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Default.CheckCircle, null, Modifier.size(19.dp))
                                    Text(data.visuals.message)
                                }
                            }
                        }
                        if (state.loaded) {
                            val limit = when (section) {
                                "today", "planning" -> 1430.dp
                                "calendar", "preparations", "history", "progress" -> 960.dp
                                else -> 800.dp
                            }
                            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.TopCenter) {
                                // Keep one NavHost instance while destinations change size.
                                PisteNavHost(nav, vm, state, Modifier.widthIn(max = limit).fillMaxSize())
                            }
                        } else {
                            Box(Modifier.weight(1f).fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                                if (loadError == null) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(16.dp),
                                    ) {
                                        CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 3.dp)
                                        Text("Ouverture du carnet d’entraînement…")
                                    }
                                } else {
                                    Box(Modifier.widthIn(max = 440.dp)) {
                                        EmptyState("Carnet indisponible", loadError.orEmpty()) {
                                            Button(onClick = vm::retryLoading) { Text("Réessayer") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PisteTopBar(
    route: String,
    root: Boolean,
    ready: Boolean,
    wide: Boolean,
    back: () -> Unit,
    add: () -> Unit,
    navigate: (Destination) -> Unit,
    openCoach: () -> Unit,
    backEnabled: Boolean,
) {
    var menu by remember { mutableStateOf(false) }
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 57.dp).padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (root) {
                if (!wide) PisteTile(Icons.AutoMirrored.Filled.TrendingUp, MaterialTheme.colorScheme.primary)
                Text(
                    if (wide) railDestinations.firstOrNull { it.route == route.substringBefore('?') }?.label.orEmpty()
                    else "HybridCoach",
                    Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                )
                if (ready) {
                    if (wide) FilledTonalButton(onClick = add, shape = MaterialTheme.shapes.small) {
                        Icon(Icons.Default.Add, "Créer une séance", Modifier.size(19.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Ajouter une séance")
                    } else {
                        FilledTonalIconButton(onClick = add, shape = MaterialTheme.shapes.small) {
                            Icon(Icons.Default.Add, "Créer une séance")
                        }
                        Box {
                            OutlinedIconButton(onClick = { menu = true }, shape = MaterialTheme.shapes.small) {
                                Icon(Icons.Default.Menu, "Plus de destinations")
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                moreDestinations.forEach { destination ->
                                    DropdownMenuItem(
                                        text = { Text(destination.label) },
                                        leadingIcon = { Icon(destination.icon, null) },
                                        onClick = { menu = false; navigate(destination) },
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                IconButton(onClick = back, enabled = backEnabled) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") }
                Text(
                    when (route.substringBefore('/').substringBefore('?')) {
                        "planning" -> "Planification avancée"
                        "editor" -> "Séance"
                        "session" -> "Détail de séance"
                        "preparation" -> "Préparation"
                        "coach" -> "Mon coach"
                        "profile" -> "Profil sportif"
                        "exercises" -> "Bibliothèque"
                        "garmin" -> "Garmin Connect"
                        "backup" -> "Sauvegarde et transfert"
                        "updates" -> "Mises à jour"
                        else -> "Modèles de séances"
                    },
                    Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                )
                if (route.startsWith("preparation/")) {
                    IconButton(onClick = openCoach) { Icon(Icons.Default.AutoAwesome, "Mon coach") }
                }
            }
        }
        HorizontalDivider()
    }
}

@Composable
private fun PisteNavigationRail(section: String, wideLabels: Boolean, navigate: (Destination) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.width(if (wideLabels) 194.dp else 66.dp).fillMaxHeight()
            .background(colors.surfaceContainerLowest).verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            Modifier.padding(start = 7.dp, top = 7.dp, bottom = 15.dp).heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PisteTile(Icons.AutoMirrored.Filled.TrendingUp, colors.primary)
            if (wideLabels) Text("HybridCoach", style = MaterialTheme.typography.titleLarge)
        }
        railsAndMenu.forEach { destination ->
            if (destination == coach || destination == templates) HorizontalDivider(Modifier.padding(vertical = 5.dp))
            val selected = section == destination.route
            Surface(
                selected = selected, onClick = { navigate(destination) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                shape = MaterialTheme.shapes.small,
                color = if (selected) colors.primaryContainer else colors.surfaceContainerLowest,
                contentColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
            ) {
                Row(
                    Modifier.padding(8.dp),
                    horizontalArrangement = if (wideLabels) Arrangement.spacedBy(9.dp) else Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(destination.icon, if (!wideLabels || destination == coach) destination.label else null, Modifier.size(20.dp))
                    if (wideLabels) Text(destination.label, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun PisteNavHost(nav: NavHostController, vm: CoachViewModel, coachState: CoachState, modifier: Modifier) {
    val state by rememberUpdatedState(coachState)
    NavHost(
        navController = nav,
        startDestination = "today",
        modifier = modifier,
        enterTransition = {
            val betweenSections = routeIsSection(initialState.destination.route) && routeIsSection(targetState.destination.route)
            fadeIn(tween(PisteMotion.Enter, easing = FastOutSlowInEasing)) +
                if (betweenSections) slideInVertically(tween(PisteMotion.Enter)) { it / 60 }
                else slideInHorizontally(tween(PisteMotion.Enter)) { it / 12 }
        },
        exitTransition = { fadeOut(tween(PisteMotion.Exit)) },
        popEnterTransition = { fadeIn(tween(PisteMotion.Enter)) + slideInHorizontally(tween(PisteMotion.Enter)) { -it / 18 } },
        popExitTransition = { fadeOut(tween(PisteMotion.Exit)) + slideOutHorizontally(tween(PisteMotion.Exit)) { it / 18 } },
    ) {
        composable("today") {
            TodayScreen(
                state,
                { nav.navigate("session/$it") },
                { nav.navigate("editor/new?date=$it&template=&prep=") },
                { nav.navigate("calendar?date=$it") { popUpTo("today") } },
                { nav.navigate("preparation/$it") },
            )
        }
        composable("coach") {
            PersonalCoachScreen(vm, state) {
                nav.navigate("calendar") {
                    popUpTo("today")
                    launchSingleTop = true
                }
            }
        }
        composable(
            "calendar?date={date}",
            arguments = listOf(navArgument("date") { defaultValue = "" }),
        ) { entry ->
            CalendarScreen(
                vm,
                state,
                { nav.navigate("session/$it") },
                { nav.navigate("editor/new?date=$it&template=&prep=") },
                { nav.navigate("planning?prep=") },
                initialDate = entry.arguments?.getString("date").orEmpty(),
            )
        }
        composable("planning?prep={prep}") { e ->
            PlanningScreen(
                vm,
                state,
                e.arguments?.getString("prep") ?: "",
                { nav.navigate("session/$it") },
                {
                    nav.navigate(
                        "editor/$it?date=${LocalDate.now()}&template=&prep="
                    )
                },
                { date, prep, template ->
                    nav.navigate(
                        "editor/new?date=$date&template=$template&prep=$prep"
                    )
                },
            )
        }
        composable("preparations") {
            PreparationsScreen(vm, state) { nav.navigate("preparation/$it") }
        }
        composable("preparation/{id}") { e ->
            PreparationScreen(
                vm,
                state,
                e.arguments!!.getString("id")!!,
                { nav.navigate("session/$it") },
                { date, id ->
                    nav.navigate("editor/new?date=$date&template=&prep=$id")
                },
                { nav.navigate("planning?prep=$it") },
            )
        }
        composable("history") {
            HistoryScreen(state) { nav.navigate("session/$it") }
        }
        composable("progress") { ProgressScreen(state) }
        composable("profile") {
            ProfileScreen(
                vm,
                { nav.popBackStack() },
                { nav.navigate("garmin") },
                { nav.navigate("backup") },
                { nav.navigate("updates") },
            )
        }
        composable("backup") { BackupScreen(vm, state) }
        composable("updates") {
            val updates: fr.hybridcoach.updates.UpdatesViewModel =
                androidx.lifecycle.viewmodel.compose.viewModel()
            UpdatesScreen(updates) { nav.navigate("backup") }
        }
        composable("garmin") {
            GarminScreen(vm, state) { nav.navigate("session/$it") }
        }
        composable("exercises") { ExerciseLibraryScreen(vm, state) }
        composable("templates") {
            TemplatesScreen(
                vm,
                state,
                { id ->
                    nav.navigate(
                        "editor/new?date=${LocalDate.now()}&template=$id&prep="
                    )
                },
                { id ->
                    nav.navigate(
                        "editor/$id?date=${LocalDate.now()}&template=edit&prep="
                    )
                },
            )
        }
        composable("editor/{id}?date={date}&template={template}&prep={prep}") { e ->
            WorkoutEditor(
                vm,
                state,
                e.arguments!!.getString("id")!!,
                e.arguments!!.getString("date") ?: LocalDate.now().toString(),
                e.arguments!!.getString("template"),
                e.arguments!!.getString("prep"),
            ) {
                nav.popBackStack()
            }
        }
        composable("session/{id}") { e ->
            SessionScreen(
                vm,
                state,
                e.arguments!!.getString("id")!!,
                {
                    nav.navigate(
                        "editor/$it?date=${LocalDate.now()}&template=&prep="
                    )
                },
                { nav.popBackStack() },
            )
        }
    }
}

private fun routeIsSection(route: String?) = railDestinations.any { it.route == route?.substringBefore('?') }
