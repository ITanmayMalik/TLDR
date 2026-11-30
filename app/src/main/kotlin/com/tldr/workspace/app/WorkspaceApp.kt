package com.tldr.workspace.app

import android.net.Uri
import androidx.activity.BackEventCompat
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import com.tldr.workspace.R
import com.tldr.workspace.core.design.EmptyPanel
import com.tldr.workspace.core.design.AppIcon
import com.tldr.workspace.core.design.ItemAction
import com.tldr.workspace.core.design.ItemActionsSheet
import com.tldr.workspace.core.design.MissingPage
import com.tldr.workspace.core.design.WorkspaceBar
import com.tldr.workspace.core.design.WorkspaceFeedbackHost
import com.tldr.workspace.core.design.workspacePopTransition
import com.tldr.workspace.core.design.workspacePushTransition
import com.tldr.workspace.core.preferences.ThemeMode
import com.tldr.workspace.core.workspace.Workspace
import com.tldr.workspace.feature.account.data.AuthAccount
import com.tldr.workspace.feature.account.ui.AccountPage
import com.tldr.workspace.feature.account.ui.AuthModel
import com.tldr.workspace.feature.account.ui.VaultSecurityDialog
import com.tldr.workspace.feature.account.data.writerName
import com.tldr.workspace.feature.chat.data.ChatIdentity
import com.tldr.workspace.feature.chat.data.ChatLink
import com.tldr.workspace.feature.chat.data.ChatRepository
import com.tldr.workspace.feature.chat.data.projectChatId
import com.tldr.workspace.feature.chat.ui.ChatSpacePage
import com.tldr.workspace.feature.chat.ui.ChatInboxPage
import com.tldr.workspace.feature.chat.ui.ChatInboxModel
import com.tldr.workspace.feature.chat.ui.ChatThreadPage
import com.tldr.workspace.feature.chat.ui.JoinChatDialog
import com.tldr.workspace.feature.chat.ui.InviteChatDialog
import com.tldr.workspace.feature.chat.ui.IncomingInvite
import com.tldr.workspace.feature.chat.ui.rememberChatTask
import com.tldr.workspace.feature.drafts.ui.ConversationPage
import com.tldr.workspace.feature.drafts.ui.DraftsPage
import com.tldr.workspace.feature.notes.data.NoteImport
import com.tldr.workspace.feature.notes.data.setNoteAuthor
import com.tldr.workspace.feature.notes.ui.EditorPage
import com.tldr.workspace.feature.notes.ui.NotePage
import com.tldr.workspace.feature.notes.ui.NotesPage
import com.tldr.workspace.feature.overview.ui.WorkspaceHub
import com.tldr.workspace.feature.projects.data.createProject
import com.tldr.workspace.feature.projects.data.openDemo
import com.tldr.workspace.feature.projects.ui.ChooseDestination
import com.tldr.workspace.feature.projects.ui.ProjectSwitcher
import com.tldr.workspace.feature.projects.ui.ProjectDeletionDialog
import com.tldr.workspace.feature.projects.ui.ProjectsPage
import com.tldr.workspace.feature.vault.data.VaultStore
import com.tldr.workspace.feature.vault.ui.VaultPage
import com.tldr.workspace.feature.work.data.reportBug
import com.tldr.workspace.feature.work.ui.BugReportDialog
import com.tldr.workspace.feature.work.ui.BugReportDraft
import com.tldr.workspace.feature.work.ui.IssuePage
import com.tldr.workspace.feature.work.ui.SharedBug
import com.tldr.workspace.feature.work.ui.WorkPage
import com.tldr.workspace.feature.work.ui.SharedWorkPage
import com.tldr.workspace.feature.projects.ui.ProjectDeleteRequestDialog
import com.tldr.workspace.ui.AccountRoute
import com.tldr.workspace.ui.BugRoute
import com.tldr.workspace.ui.ConversationRoute
import com.tldr.workspace.ui.ChatSpaceRoute
import com.tldr.workspace.ui.ChatThreadRoute
import com.tldr.workspace.ui.SavedDraftsRoute
import com.tldr.workspace.ui.SharedWorkRoute
import com.tldr.workspace.ui.EditorRoute
import com.tldr.workspace.ui.HubRoute
import com.tldr.workspace.ui.HubTab
import com.tldr.workspace.ui.IncomingNote
import com.tldr.workspace.ui.IssueRoute
import com.tldr.workspace.ui.NoteRoute
import com.tldr.workspace.ui.ProjectTab
import com.tldr.workspace.ui.SectionRoute
import com.tldr.workspace.ui.WorkView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Stable
internal class AppActions(
    val open: (NavKey) -> Unit,
    val back: () -> Unit,
    val openNoteAfterEdit: (String, String) -> Unit,
    val importFiles: (String) -> Unit,
    val share: (String) -> Unit,
)

/**
 * Renders typed workspace navigation, Android document import, and app-wide feedback.
 * @param model Workspace state and operations.
 * @param incoming Incoming share awaiting a destination.
 * @param consume Clears the incoming share.
 * @param share Sends encrypted text to the Android share sheet.
 * @param protectWindow Applies screenshot protection while the vault is visible.
 * @param theme Selected appearance.
 * @param auth Manages account security and appearance preferences.
 * @param account The signed-in Firebase account.
 * @param username Permanent username for the signed-in account.
 * @param chat Live project chat transport.
 * @param signOut Ends the current account session.
 */
@Composable
internal fun WorkspaceApp(
    model: WorkspaceModel, incoming: IncomingNote?, consume: () -> Unit,
    share: (String) -> Unit, protectWindow: (Boolean) -> Unit, theme: ThemeMode,
    auth: AuthModel, account: AuthAccount, username: String, chat: ChatRepository, signOut: () -> Unit,
    inviteCode: String?, consumeInvite: () -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val noteAuthor by model.noteAuthor.collectAsStateWithLifecycle(initialValue = "")
    val writer = account.writerName(noteAuthor, username)
    val chatIdentity = ChatIdentity(account.uid, writer)
    LaunchedEffect(state.loading, chatIdentity) {
        if (!state.loading) chat.syncMemberNames(chatIdentity)
    }
    val session by auth.state.collectAsStateWithLifecycle()
    val navigation = rememberWorkspaceNavigation()
    val route = navigation.route
    val section = navigation.projectSection
    val selected = state.projects.firstOrNull {
        route != AccountRoute && it.id == (section?.project ?: (route as? IssueRoute)?.project)
    }
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    var recentProjects by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var showSwitcher by rememberSaveable { mutableStateOf(false) }
    var deletingProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var projectMenuId by rememberSaveable { mutableStateOf<String?>(null) }
    var invitingProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var accountSecurity by remember { mutableStateOf(false) }
    var sharedProjectMenu by remember { mutableStateOf<ChatLink?>(null) }
    var requestingProjectDeletion by remember { mutableStateOf<ChatLink?>(null) }
    val scope = rememberCoroutineScope()
    val projectMenu: (String) -> Unit = { if (!state.saving && !state.importing) projectMenuId = it }
    val secure = route != AccountRoute && section?.tab == ProjectTab.Vault
    SideEffect { if (secure) protectWindow(true) }
    LaunchedEffect(secure) {
        if (!secure) {
            delay(1_000)
            protectWindow(false)
        }
    }
    var importProject by rememberSaveable { mutableStateOf<String?>(null) }
    var importAuthor by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files: List<Uri> ->
        importProject?.let { if (files.isNotEmpty()) model.import(it, files, addedBy = importAuthor.ifBlank { writer }) }
        importProject = null
        importAuthor = ""
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); model.clearMessage() }
    }
    LaunchedEffect(state.undo?.key) {
        val undo = state.undo ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(undo.message, actionLabel = "Undo", withDismissAction = true,
            duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) model.undoWork(undo.key)
        else model.dismissUndo(undo.key)
    }
    val actions = AppActions(
        open = { navigation.open(it) },
        back = {
            if (!state.saving) {
                if (secure) model.lockVault()
                if (route == AccountRoute) auth.clearAccountNotice()
                navigation.back()
            }
        },
        openNoteAfterEdit = { projectId, noteId ->
            if (navigation.route is EditorRoute) navigation.back()
            navigation.open(NoteRoute(projectId, noteId), HubTab.Projects)
        },
        importFiles = { id ->
            importProject = id
            importAuthor = writer
            picker.launch(arrayOf("text/plain", "text/markdown", "text/x-markdown", "text/html", NoteImport.DOCX))
        },
        share = share,
    )
    val openProject: (String, WorkView?) -> Unit = { id, view ->
        recentProjects = (listOf(id) + recentProjects.filterNot { it == id }).take(4)
        model.lockVault()
        navigation.openProject(if (view == null) SectionRoute(id, ProjectTab.Notes) else SectionRoute(id, ProjectTab.Work, view))
    }
    val chooseProject: (String) -> Unit = { id -> openProject(id, null) }
    val returnToProjects: () -> Unit = {
        model.lockVault()
        navigation.browseProjects()
    }
    val selectWorkspaceTab: (HubTab) -> Unit = { tab ->
        if (tab != navigation.tab) {
            if (secure) model.lockVault()
            showSwitcher = false
            if (route == AccountRoute) auth.clearAccountNotice()
            navigation.select(tab)
        }
    }
    LaunchedEffect(route, selected?.id) {
        if (state.vault != null && (section?.tab != ProjectTab.Vault || selected?.id != state.vault?.projectId)) {
            model.lockVault()
        }
    }
    WorkspaceNavigationShell(
        navigation.tab, !state.loading && !state.saving && !session.busy,
        showNavigation = route !is NoteRoute && route !is EditorRoute && route !is ChatThreadRoute, select = selectWorkspaceTab,
    ) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { WorkspaceFeedbackHost(snackbar) },
            topBar = {
                if (route !is ChatThreadRoute) {
                    Column {
                        WorkspaceBar(
                            title = when {
                                route == AccountRoute -> "Account & settings"
                                selected != null -> selected.title
                                navigation.tab in listOf(HubTab.Home, HubTab.Projects) -> stringResource(R.string.app_name)
                                else -> navigation.tab.label
                            },
                            projectSelected = selected != null,
                            canGoBack = route !is HubRoute,
                            back = {
                                if (backDispatcher != null && (!state.loadFailed || route == AccountRoute)) {
                                    backDispatcher.onBackPressed()
                                } else actions.back()
                            },
                            switch = {
                                if (!state.saving) {
                                    if (secure) model.lockVault()
                                    showSwitcher = true
                                }
                            },
                            account = if ((route is HubRoute || route is SectionRoute) && !state.saving) ({
                                if (secure) model.lockVault()
                                auth.clearAccountNotice()
                                navigation.open(AccountRoute)
                            }) else null,
                        )
                        if (route is SectionRoute && selected != null && route.tab != ProjectTab.Drafts) {
                            ProjectSectionTabs(route.tab, !state.saving) { tab ->
                                if (tab != route.tab) {
                                    if (secure) model.lockVault()
                                    navigation.selectProjectSection(SectionRoute(route.project, tab))
                                }
                            }
                        }
                    }
                }
            },
        ) { insets ->
            Column(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets)) {
                if (state.loading || state.saving || state.importing) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (state.importing) Text("Importing documents…", Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                when {
                    state.loading && route != AccountRoute -> EmptyPanel("Opening workspace", "Reading your saved projects.")
                    state.loadFailed && route != AccountRoute ->
                        EmptyPanel("Workspace unavailable", "Your workspace file could not be opened.", "Retry", model::reload)
                    else -> NavDisplay(
                        modifier = Modifier.fillMaxSize().clipToBounds(),
                        onBack = actions.back,
                        transitionSpec = { workspacePushTransition() },
                        popTransitionSpec = { workspacePopTransition() },
                        predictivePopTransitionSpec = { edge ->
                            workspacePopTransition(
                                direction = if (edge == BackEventCompat.EDGE_RIGHT) -1 else 1,
                                predictive = true,
                            )
                        },
                        entries = navigation.entries(entryProvider {
                            entry<AccountRoute> {
                                NavScreenSurface {
                                    AccountPage(
                                        account = account,
                                        username = username,
                                        displayName = noteAuthor,
                                        theme = theme,
                                        authState = session,
                                        sync = state.sync,
                                        canEditName = !state.loading && !state.loadFailed,
                                        canSignOut = !state.saving && !state.importing,
                                        saveName = model::setNoteAuthor,
                                        setTheme = auth::setTheme,
                                        resetPassword = auth::sendAccountPasswordReset,
                                        syncNow = model::syncNow,
                                        signOut = signOut,
                                        setupTwoFactor = { accountSecurity = true },
                                    )
                                }
                            }
                            entry<HubRoute> { key ->
                                NavScreenSurface {
                                    if (key.tab == HubTab.Projects) {
                                        var joiningChat by rememberSaveable { mutableStateOf(false) }
                                        var chatLinksRetry by remember { mutableIntStateOf(0) }
                                        val links by remember(account.uid, chatLinksRetry) { chat.links(account.uid) }
                                            .collectAsStateWithLifecycle(null)
                                        ProjectsPage(
                                            state.projects, state.saving, chooseProject,
                                            openDemo = { model.saveRecord({ openDemo() }, chooseProject) },
                                            sharedChats = links?.getOrNull().orEmpty().filterNot { it.owner },
                                            chatLinksFailed = links?.isFailure == true,
                                            retryChats = { chatLinksRetry++ },
                                            joinChat = { joiningChat = true },
                                            openChat = { id -> actions.open(ChatSpaceRoute(id)) },
                                            projectActions = projectMenu,
                                            sharedActions = { sharedProjectMenu = it },
                                        ) { name ->
                                            model.saveRecord({ createProject(name) }, chooseProject)
                                        }
                                        if (joiningChat) JoinChatDialog({ joiningChat = false }) { code ->
                                            val id = chat.join(chatIdentity, code)
                                            joiningChat = false
                                            actions.open(ChatSpaceRoute(id))
                                        }
                                    } else if (key.tab == HubTab.Chats) {
                                        val inbox: ChatInboxModel = viewModel(key = "chat-inbox:${account.uid}",
                                            factory = remember(chat, account.uid) {
                                                viewModelFactory { initializer { ChatInboxModel(chat, account.uid) } }
                                            })
                                        val conversations by inbox.links.collectAsStateWithLifecycle()
                                        val directory by inbox.directory.collectAsStateWithLifecycle()
                                        val chatStates by inbox.chatStates.collectAsStateWithLifecycle()
                                        val existingSpaces = remember(conversations) {
                                            conversations?.getOrNull().orEmpty().map(ChatLink::id).toSet()
                                        }
                                        val unenabledProjects = remember(conversations, state.projects, account.uid) {
                                            if (conversations?.isSuccess == true) {
                                                state.projects.filter { projectChatId(account.uid, it.id) !in existingSpaces }
                                            } else emptyList()
                                        }
                                        ChatInboxPage(
                                            uid = account.uid,
                                            links = conversations,
                                            directory = directory,
                                            chatStates = chatStates?.getOrNull().orEmpty(),
                                            unenabledProjects = unenabledProjects,
                                            retry = inbox::retry,
                                            observeDirects = inbox::observeDirects,
                                            join = { inbox.join(chatIdentity, it) },
                                            startProjectChat = { project ->
                                                val space = inbox.enableProjectChat(chatIdentity, project.id, project.title)
                                                actions.open(ChatThreadRoute(space, null, project.title))
                                            },
                                            setArchived = inbox::setArchived,
                                            deleteForMe = inbox::deleteForMe,
                                            openGroup = { id, title -> actions.open(ChatThreadRoute(id, null, title)) },
                                            openDirect = { contact ->
                                                val id = inbox.openDirect(chatIdentity, contact)
                                                actions.open(ChatThreadRoute(contact.space, id, contact.name))
                                            },
                                        )
                                    } else {
                                        WorkspaceHub(key.tab, state.projects, account.uid, writer, recentProjects, openProject,
                                            openIssue = { project, issue -> navigation.open(IssueRoute(project, issue, key.tab), key.tab) },
                                            projectActions = projectMenu,
                                            showProjects = returnToProjects, showAllWork = { selectWorkspaceTab(HubTab.Work) },
                                        )
                                    }
                                }
                            }
                            entry<SectionRoute> { key ->
                                NavScreenSurface {
                                    val project = state.projects.firstOrNull { it.id == key.project }
                                    if (project == null) MissingPage(returnToProjects)
                                    else when (key.tab) {
                                        ProjectTab.Notes -> NotesPage(project, actions, model, state.importing || state.saving)
                                        ProjectTab.Work -> WorkPage(project, model, state.saving, writer, key.workView) { issue ->
                                            actions.open(IssueRoute(project.id, issue))
                                        }
                                        ProjectTab.Drafts -> {
                                            val space = projectChatId(account.uid, project.id)
                                            ChatSpacePage(
                                                repository = chat, identity = chatIdentity, spaceId = space, project = project,
                                                openThread = { id, title -> actions.open(ChatThreadRoute(space, id, title)) },
                                                openJoined = { id -> actions.open(ChatSpaceRoute(id)) },
                                                showDrafts = { actions.open(SavedDraftsRoute(project.id)) },
                                                openWork = { actions.open(SharedWorkRoute(space, project.id)) },
                                                back = actions.back,
                                            )
                                        }
                                        ProjectTab.Vault -> {
                                            VaultPage(project, account.uid, state.vaultGeneration, state.vault, model, actions, state.saving,
                                                state.vaultFailure?.takeIf { it.projectId == project.id }, account, auth)
                                        }
                                    }
                                }
                            }
                            entry<NoteRoute> { key ->
                                NavScreenSurface {
                                    val project = state.projects.firstOrNull { it.id == key.project }
                                    val note = project?.notes?.firstOrNull { it.id == key.id }
                                    if (note == null) MissingPage(actions.back)
                                    else NotePage(key.project, note, model, actions, state.saving, writer)
                                }
                            }
                            entry<IssueRoute> { key ->
                                NavScreenSurface {
                                    val project = state.projects.firstOrNull { it.id == key.project }
                                    val issue = project?.tasks?.firstOrNull { it.id == key.id }
                                    if (project == null || issue == null) MissingPage(actions.back)
                                    else IssuePage(project, issue, model, state.saving, writer, chatIdentity, chat) {
                                        if (navigation.route == key) navigation.back()
                                    }
                                }
                            }
                            entry<EditorRoute> { key ->
                                NavScreenSurface {
                                    val project = state.projects.firstOrNull { it.id == key.project }
                                    val note = project?.notes?.firstOrNull { it.id == key.id }
                                    if (project == null || (key.id != null && note == null)) MissingPage(actions.back)
                                    else EditorPage(key.project, note, model, actions, state.saving, account.uid, key.folderPath, writer)
                                }
                            }
                            entry<ConversationRoute> { key ->
                                NavScreenSurface {
                                    val channel = state.projects.firstOrNull { it.id == key.project }?.conversations?.firstOrNull { it.id == key.id }
                                    if (channel == null) MissingPage(actions.back)
                                    else ConversationPage(key.project, channel, model, state.saving)
                                }
                            }
                            entry<SavedDraftsRoute> { key ->
                                NavScreenSurface {
                                    val project = state.projects.firstOrNull { it.id == key.project }
                                    if (project == null) MissingPage(actions.back)
                                    else DraftsPage(project, model, actions, state.saving)
                                }
                            }
                            entry<ChatSpaceRoute> { key ->
                                NavScreenSurface {
                                    ChatSpacePage(
                                        repository = chat, identity = chatIdentity, spaceId = key.id, project = null,
                                        openThread = { id, title -> actions.open(ChatThreadRoute(key.id, id, title)) },
                                        openJoined = { id -> actions.open(ChatSpaceRoute(id)) },
                                        showDrafts = null, openWork = { actions.open(SharedWorkRoute(key.id)) }, back = actions.back,
                                    )
                                }
                            }
                            entry<SharedWorkRoute> { key ->
                                NavScreenSurface {
                                    SharedWorkPage(chat, chatIdentity, key.space,
                                        deleteProject = key.ownerProject?.let { id -> { deletingProjectId = id } })
                                }
                            }
                            entry<ChatThreadRoute> { key ->
                                NavScreenSurface {
                                    val ownerProject = state.projects.firstOrNull { projectChatId(account.uid, it.id) == key.space }
                                    ChatThreadPage(
                                        repository = chat, identity = chatIdentity, spaceId = key.space, directId = key.direct,
                                        title = key.title,
                                        openWork = { actions.open(SharedWorkRoute(key.space, ownerProject?.id)) },
                                        showDrafts = ownerProject?.let { project -> { actions.open(SavedDraftsRoute(project.id)) } },
                                        back = actions.back,
                                    )
                                }
                            }
                            entry<BugRoute> { key ->
                                NavScreenSurface {
                                    val project = state.projects.firstOrNull { it.id == key.project }
                                    if (project == null) MissingPage(actions.back)
                                    else {
                                        WorkPage(project, model, state.saving, writer, WorkView.Board) { issue ->
                                            actions.open(IssueRoute(project.id, issue))
                                        }
                                        BugReportDialog(BugReportDraft(), state.saving, actions.back) { bug ->
                                            model.saveRecord({ reportBug(key.project, null, bug.title, bug.description(), null, writer) }) { issue ->
                                                navigation.replaceDetail(key, IssueRoute(key.project, issue))
                                            }
                                        }
                                    }
                                }
                            }
                        }),
                    )
                }
            }
        }
    }
    if (showSwitcher && selected != null) {
        ProjectSwitcher(
            projects = state.projects, selected = selected,
            dismiss = { showSwitcher = false },
            choose = { id -> showSwitcher = false; chooseProject(id) },
            allProjects = { showSwitcher = false; returnToProjects() },
            delete = { showSwitcher = false; deletingProjectId = selected.id },
            actions = { id -> showSwitcher = false; projectMenu(id) },
            quickAction = { next ->
                showSwitcher = false
                model.lockVault()
                val tab = when (next) {
                    is BugRoute -> ProjectTab.Work
                    is SectionRoute -> next.tab
                    else -> ProjectTab.Notes
                }
                navigation.openProject(SectionRoute(selected.id, tab))
                if (next !is SectionRoute) actions.open(next)
            },
        )
    }
    state.projects.firstOrNull { it.id == deletingProjectId }?.let { project ->
        ProjectDeletionDialog(project.title, state.saving, { deletingProjectId = null }) { name ->
            model.deleteProject(project.id, name) {
                deletingProjectId = null
                recentProjects = recentProjects.filterNot { it == project.id }
                returnToProjects()
            }
        }
    }
    state.projects.firstOrNull { it.id == projectMenuId }?.let { project ->
        ItemActionsSheet(project.title, listOf(
            ItemAction("Invite teammate", AppIcon.Account) { invitingProjectId = project.id },
            ItemAction("Delete project", AppIcon.Delete, destructive = true) { deletingProjectId = project.id },
        )) { projectMenuId = null }
    }
    state.projects.firstOrNull { it.id == invitingProjectId }?.let { project ->
        InviteChatDialog(dismiss = { invitingProjectId = null }) { email ->
            val space = chat.createSpace(chatIdentity, project.id, project.title)
            chat.createInvite(space, email)
        }
    }
    sharedProjectMenu?.let { link ->
        ItemActionsSheet(link.title, listOf(
            ItemAction("Ask owner to delete project", AppIcon.Delete) { requestingProjectDeletion = link },
        )) { sharedProjectMenu = null }
    }
    requestingProjectDeletion?.let { link ->
        val request = rememberChatTask()
        ProjectDeleteRequestDialog(link.title, request, dismiss = { requestingProjectDeletion = null }) {
            request.run("Could not send the request. Check project access and try again.") {
                chat.sendToOwner(link.id, account.uid, "Please delete the project “${link.title}”.")
                requestingProjectDeletion = null
                scope.launch { snackbar.showSnackbar("Request sent to the project owner.") }
            }
        }
    }
    inviteCode?.let { code ->
        IncomingInvite(code, chatIdentity, chat, consumeInvite) { id -> actions.open(ChatSpaceRoute(id)) }
    }
    if (accountSecurity) VaultSecurityDialog(account, auth, "Enable authenticator codes for this account and vault access.",
        { accountSecurity = false }, { accountSecurity = false })

    state.report?.let { report ->
        AlertDialog(
            onDismissRequest = model::clearReport,
            title = { Text("Import complete") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${report.imported} imported · ${report.failures.size} failed")
                    report.failures.take(8).forEach { Text(it) }
                    if (report.failures.size > 8) Text("${report.failures.size - 8} more files failed.")
                }
            },
            confirmButton = { TextButton(onClick = model::clearReport) { Text("Done") } },
        )
    }
    if (incoming != null && !state.loading && !state.loadFailed && !state.importing) {
        if (incoming.bug) {
            SharedBug(incoming, state, model, consume) { id ->
                openProject(id, WorkView.Board)
            }
        } else if (incoming.text.trim().startsWith(VaultStore.SHARE_PREFIX)) {
            AlertDialog(
                onDismissRequest = consume,
                title = { Text("Encrypted vault transfer") },
                text = { Text("Open a project vault and paste the transfer under Import secret.") },
                confirmButton = { TextButton(onClick = consume) { Text("Close") } },
            )
        } else ChooseDestination("Import shared note", "Import", state.projects, state.saving, consume) { projectId, newName ->
            val document = if (incoming.uri == null) NoteImport.Document(incoming.title, incoming.text) else null
            val files = listOfNotNull(incoming.uri)
            val send: (String) -> Unit = { id ->
                chooseProject(id)
                model.import(id, files, document, writer)
                consume()
            }
            if (projectId != null) send(projectId)
            else model.saveRecord({ createProject(newName.orEmpty()) }, send)
        }
    }
}

/**
 * Gives each navigation entry an opaque surface and subtle sliding edge elevation so stacked
 * screens never bleed through during push, pop, or predictive-back transitions.
 */
@Composable
private fun NavScreenSurface(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        shadowElevation = 6.dp,
    ) {
        Box(Modifier.fillMaxSize().clipToBounds()) {
            content()
        }
    }
}
