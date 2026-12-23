package com.droidlink.app

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun FriendButton(text: String, accent: Color, enabled: Boolean, modifier: Modifier = Modifier, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = click, enabled = enabled,
        modifier = modifier.heightIn(min = 46.dp).onFocusChanged { focused = it.isFocused },
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused) Color.White else accent.copy(alpha = .5f)),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = if (focused) Color.Black else accent,
            containerColor = if (focused) accent else Color.Transparent,
            disabledContentColor = Color.Gray
        ), contentPadding = PaddingValues(horizontal = 12.dp)
    ) { Text(text, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
}

@Composable
private fun FriendField(label: String, value: String, accent: Color, secret: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, onChange, label = { Text(label) }, singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White,
            unfocusedLabelColor = Color.LightGray, focusedLabelColor = accent, cursorColor = accent, focusedBorderColor = accent)
    )
}

@Composable
private fun FriendRowActions(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(8.dp),content = content)
}

@Composable
fun FriendsContent(
    state: FriendState, repo: FriendsRepository, localName: String, accent: Color, panel: Color, muted: Color,
    onHome: () -> Unit, copyId: () -> Unit, onPlay: (String) -> Unit, onInvite: (FriendInvite) -> Unit
) {
    var tab by remember(state.id) { mutableStateOf(if (state.id.isEmpty()) "Account" else state.alertTab) }
    var dialog by remember(state.id) { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var term by remember(state.id) { mutableStateOf("") }
    var handle by remember(state.id) { mutableStateOf("") }
    var email by remember(state.id) { mutableStateOf("") }
    var password by remember(state.id,tab) { mutableStateOf("") }
    val tabs = remember { listOf("Friends","Requests","Add","Blocked","Account") }
    val focus = remember { tabs.map { FocusRequester() } }
    val input = LocalInputModeManager.current
    val ready = state.connected && !state.loading
    val back = { if (tab != "Friends" && state.id.isNotEmpty()) tab = "Friends" else onHome() }
    BackHandler(enabled = dialog == null) { back() }
    LaunchedEffect(tab, state.id) {
        if (state.id.isNotEmpty()) {
            input.requestInputMode(InputMode.Keyboard)
            focus[tabs.indexOf(tab)].requestFocus()
        }
    }
    Column(Modifier.fillMaxSize().onPreviewKeyEvent {
        val event = it.nativeKeyEvent
        if (event.keyCode != KeyEvent.KEYCODE_BUTTON_B) false
        else { if (event.action == KeyEvent.ACTION_UP) back(); true }
    },horizontalAlignment = Alignment.CenterHorizontally) {
        if (state.id.isNotEmpty()) FriendRowActions {
            tabs.forEachIndexed { index,page ->
                FriendButton(page,if (tab == page) accent else muted, enabled = true,
                    modifier = Modifier.focusRequester(focus[index]).focusProperties {
                        left = focus.getOrNull(index-1) ?: FocusRequester.Cancel
                        right = focus.getOrNull(index+1) ?: FocusRequester.Cancel
                    }) { tab = page }
            }
        }
        if (state.loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = accent)
        if (state.status.isNotBlank()) Text(state.status,color = accent, fontSize = 13.sp, maxLines = 3)
        if (state.id.isNotEmpty() && !state.connected) Text("Offline · reconnecting", color = muted)
        // Each tab owns its list. A shared one reused its first row between tabs and could keep showing the old tab. It always opens at the top.
        key(tab, state.id) { LazyColumn(
            state = remember { LazyListState() }, modifier = Modifier.weight(1f).widthIn(max = 600.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 10.dp)
        ) {
            if (tab == "Account") {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (BuildConfig.FRIENDS_LOCAL) "FRIENDS  /  LOCAL TEST" else "FRIENDS", color = accent, fontWeight = FontWeight.Black)
                        if (BuildConfig.FRIENDS_LOCAL) Text("Use test credentials only. This build connects to local Firebase emulators.",color = muted)
                        if (state.id.isEmpty()) {
                            Text("Connect to get a Friend ID or sign in to recover an existing one.", color = Color.White)
                            FriendButton("CONNECT FRIENDS",accent,!state.loading) { repo.start(localName) }
                        } else {
                            Text(state.profileName, color = Color.White, fontSize = 20.sp,fontWeight = FontWeight.Bold)
                            Text(state.id,color = muted,fontSize = 12.sp)
                            FriendButton("COPY FRIEND ID",accent,true,click = copyId)
                            if (state.handle.isEmpty()) {
                                FriendField("Permanent handle",handle,accent) { handle = it.take(21) }
                                FriendButton("RESERVE HANDLE",accent,ready && FriendPolicy.handle(handle) != null) {
                                    val chosen = handle
                                    dialog = "Keep @${FriendPolicy.handle(chosen)} as your permanent handle?" to { repo.reserveHandle(chosen) }
                                }
                            } else Text("@${state.handle}",color = accent)
                        }
                        if (!state.linked) {
                            if (state.id.isNotEmpty()) Text("Link your account before signing out or switching devices.",color = muted)
                            FriendField("Email",email,accent) { email = it.take(254) }
                            FriendField("Password",password,accent,true) { password = it.take(128) }
                            FriendButton(if (state.id.isEmpty()) "SIGN IN" else "LINK ACCOUNT",accent,
                                email.isNotBlank() && password.length >= 6 && !state.loading) {
                                if (state.id.isEmpty()) repo.signIn(email,password,localName) else repo.link(email,password)
                                password = ""
                            }
                            if (state.id.isEmpty()) FriendButton("RESET PASSWORD",muted,email.isNotBlank() && !state.loading) { repo.resetPassword(email) }
                        } else if (!state.verified) FriendRowActions {
                            FriendButton("CHECK VERIFICATION",accent,ready) { repo.verify(false) }
                            FriendButton("RESEND",muted,ready) { repo.verify(true) }
                        } else Text("Linked and verified",color = accent)
                    }
                }
                if (state.id.isNotEmpty()) {
                    items(listOf("visible" to "Show availability", "requests" to "Allow friend requests",
                        "search" to "Let players find me by name",
                        "invites" to "Allow game invites", "quiet" to "Do Not Disturb",
                        "requestAlerts" to "Request alerts", "acceptAlerts" to "Acceptance alerts", "inviteAlerts" to "Invite alerts")) { (key,label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label,Modifier.weight(1f),color = Color.White)
                            Switch(state.enabled(key),{ repo.preference(key,it) },enabled = ready,
                                colors = SwitchDefaults.colors(checkedTrackColor = accent,checkedThumbColor = Color.Black))
                        }
                    }
                    item {
                        FriendButton("SIGN OUT",muted,!state.loading) {
                            val prompt = if (state.linked) "Sign out of Friends on this device?"
                                else "You cannot recover an unlinked Friend ID after signing out. Sign out anyway?"
                            dialog = prompt to { repo.signOut() }
                        }
                    }
                }
            } else if (tab == "Add") {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FriendField("Name, @handle or Friend ID",term,accent) { term = it.take(128); repo.clearSearch() }
                        FriendButton("FIND PLAYER",accent,ready && FriendPolicy.searchable(term)) { repo.search(term) }
                        state.results.forEach { result ->
                            Text(result.name,color = Color.White,fontWeight = FontWeight.Bold)
                            // Names are not unique, so show something that is.
                            Text(if (result.handle.isEmpty()) "ID ${result.id}" else "@${result.handle}  ·  ID ${result.id}",color = muted,fontSize = 12.sp)
                            FriendRowActions {
                                FriendButton("SEND REQUEST",accent,ready) { repo.addFriend(result.id) }
                                FriendButton("BLOCK",muted,ready) { dialog = "Block ${result.name}?" to { repo.block(result.id) } }
                            }
                        }
                        Text("Your Friend ID",color = muted)
                        Text(state.id,color = Color.White,fontSize = 13.sp)
                        FriendButton("COPY MY ID",accent,true,click = copyId)
                    }
                }
            } else if (tab == "Blocked") {
                if (state.blocked.isEmpty()) item { Text("No blocked players on this page.",color = muted) }
                items(state.blocked.toList(),key = { it }) { id ->
                    Column {
                        Text(id,color = Color.White)
                        FriendButton("UNBLOCK",accent,ready) { repo.unblock(id) }
                    }
                }
                item { FriendRowActions {
                    if (state.previousBlocks) FriendButton("PREVIOUS",accent,true) { repo.turnPage(false,true) }
                    if (state.moreBlocks) FriendButton("NEXT",accent,true) { repo.turnPage(true,true) }
                } }
            } else {
                if (tab == "Friends") items(state.invites,key = { "invite-"+it.sender }) { invite ->
                    Text("${invite.displayName} invited you to play", color = Color.White)
                    FriendRowActions {
                        FriendButton("ACCEPT",accent,ready) { onInvite(invite) }
                        FriendButton("DECLINE",muted,ready) { repo.dismissInvite(invite) }
                    }
                }
                val accepted = tab == "Friends"
                val entries = state.entries.filter { (it.relationship.status == "accepted") == accepted }
                if (entries.isEmpty()) item {
                    Text(if (accepted) "No friends on this page. Choose Add to find a player."
                        else "No pending requests on this page.",color = muted)
                }
                items(entries,key = { it.relationship.key }) { entry ->
                    val edge = entry.relationship
                    val incoming = edge.recipient == state.id
                    val peer = edge.other(state.id)
                    Column(Modifier.fillMaxWidth().background(panel,RoundedCornerShape(14.dp)).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.size(38.dp).background(accent.copy(alpha=.15f),CircleShape),contentAlignment = Alignment.Center) {
                                Text(entry.displayName.take(1).uppercase(),color = accent,fontWeight = FontWeight.Black)
                            }
                            Column {
                                Text(entry.displayName,color = Color.White,fontWeight = FontWeight.Bold)
                                Text(if (accepted) entry.label else if (incoming) "Incoming request" else "Sent request",
                                    color = if (entry.available) accent else muted,fontSize = 13.sp)
                                Text(peer,color = muted,fontSize = 11.sp)
                            }
                        }
                        FriendRowActions {
                            if (accepted) FriendButton("INVITE TO PLAY",accent,ready && entry.available) { onPlay(peer) }
                            if (accepted) FriendButton("REMOVE",muted,ready) {
                                dialog = "Remove ${entry.displayName}?" to { repo.remove(edge) }
                            } else if (incoming) {
                                FriendButton("ACCEPT",accent,ready) { repo.accept(edge) }
                                FriendButton("DECLINE",muted,ready) { repo.remove(edge) }
                            } else FriendButton("CANCEL REQUEST",muted,ready) { repo.remove(edge) }
                            FriendButton("BLOCK",muted,ready) {
                                dialog = "Block ${entry.displayName} and remove this connection?" to { repo.block(peer) }
                            }
                        }
                    }
                }
                item { FriendRowActions {
                    if (state.previousPage) FriendButton("PREVIOUS",accent,true) { repo.turnPage(false) }
                    if (state.nextPage) FriendButton("NEXT",accent,true) { repo.turnPage(true) }
                    FriendButton("REFRESH",muted,true) { repo.refresh() }
                } }
            }
        } }
    }
    dialog?.let { (title,action) ->
        AlertDialog(onDismissRequest = { dialog = null },title = { Text(title) },
            confirmButton = { TextButton(onClick = { dialog = null; action() }) { Text("Confirm") } },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } })
    }
}
