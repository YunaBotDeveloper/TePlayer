package app.yunaplayer

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role

/** The row for the settings. Switching it on opens Discord's page, switching it off forgets the login. */
@Composable
fun DiscordSetting() {
    if (BuildConfig.DISCORD_APP.isEmpty()) return // built without an ID, see build.gradle.kts
    val context = LocalContext.current
    val login by Discord.login(context).collectAsState()
    SettingRow(
        R.drawable.forum,
        "Discord",
        Discord.problem ?: "Show the song you play on your profile",
        Modifier.toggleable(login != null, role = Role.Switch) { if (it) Discord.signIn(context) else Discord.signOut() },
    ) { Switch(login != null, null) }
    if (login != null) {
        val line by Discord.line.collectAsState()
        SettingChoice(R.drawable.person, "Under your name", DiscordLine.entries, line, DiscordLine::label) { Discord.chooseLine(context, it) }
    }
}

/** Discord's page ends here. This has no screen, it only passes the answer on and brings YunaPlayer back. */
class DiscordLoginActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.data?.let { Discord.finishSignIn(this, it) }
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }
}
