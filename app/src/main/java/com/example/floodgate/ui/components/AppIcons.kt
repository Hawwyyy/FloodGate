package com.example.floodgate.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.example.floodgate.R
import com.example.floodgate.ui.theme.FloodGateSize

/**
 * Every icon in the app: Lucide (24 grid, stroke 2, round caps and joins), one glyph per meaning.
 * Look an icon up here by what it means; never reach for a drawable directly, so one meaning never
 * ends up with two glyphs, or one glyph with two meanings. Regenerate assets with tools/lucide/svg2vector.py.
 */
object AppIcons {
    // Status (paired with a tone colour; never colour alone)
    @DrawableRes val Ok = R.drawable.lucide_circle_check            // healthy, all clear, done
    @DrawableRes val Warning = R.drawable.lucide_triangle_alert     // needs attention
    @DrawableRes val Danger = R.drawable.lucide_octagon_alert       // critical, fault, failed
    @DrawableRes val Error = R.drawable.lucide_circle_x             // couldn't load, request failed
    @DrawableRes val Info = R.drawable.lucide_info                  // information, hint
    @DrawableRes val Inactive = R.drawable.lucide_circle_dashed     // offline, unknown, no data yet
    @DrawableRes val Manual = R.drawable.lucide_hand                // manual control is in effect

    // Domain
    @DrawableRes val Flood = R.drawable.lucide_waves                // flood incident
    @DrawableRes val WaterLevel = R.drawable.lucide_droplets        // water level reading
    @DrawableRes val Alerts = R.drawable.lucide_bell                // alerts and notifications
    @DrawableRes val GateOpen = R.drawable.lucide_door_open         // gate open / OPEN command
    @DrawableRes val GateClosed = R.drawable.lucide_door_closed     // gate closed / CLOSE command
    @DrawableRes val AutoMode = R.drawable.lucide_refresh_cw        // automatic control / AUTO command
    @DrawableRes val Floodgates = R.drawable.lucide_fence           // the floodgate devices
    @DrawableRes val Barrier = R.drawable.lucide_shield             // barrier protection deploying
    @DrawableRes val SystemStatus = R.drawable.lucide_activity      // system health
    @DrawableRes val Online = R.drawable.lucide_wifi                // connected
    @DrawableRes val Offline = R.drawable.lucide_wifi_off           // a floodgate stopped reporting
    @DrawableRes val Vision = R.drawable.lucide_camera              // camera / vision source
    @DrawableRes val Decision = R.drawable.lucide_scale             // decision service source
    @DrawableRes val Person = R.drawable.lucide_user                // a person (User / Home Owner) source
    @DrawableRes val Device = R.drawable.lucide_cpu                 // the device's own events

    // Actions and navigation
    @DrawableRes val Home = R.drawable.lucide_house
    @DrawableRes val Settings = R.drawable.lucide_settings
    @DrawableRes val Back = R.drawable.lucide_arrow_left
    @DrawableRes val Forward = R.drawable.lucide_chevron_right      // open details
    @DrawableRes val Expand = R.drawable.lucide_chevron_down        // expand, pick from a list
    @DrawableRes val Add = R.drawable.lucide_plus
    @DrawableRes val Selected = R.drawable.lucide_check             // the selected or current option
    @DrawableRes val Locked = R.drawable.lucide_lock                // restricted access
    @DrawableRes val Empty = R.drawable.lucide_inbox                // nothing here yet
    @DrawableRes val Email = R.drawable.lucide_mail
    @DrawableRes val ShowPassword = R.drawable.lucide_eye
    @DrawableRes val HidePassword = R.drawable.lucide_eye_off
    @DrawableRes val MarkRead = R.drawable.lucide_check_check       // mark activity as read
    @DrawableRes val Dismiss = R.drawable.lucide_trash_2            // remove an item from the feed
    @DrawableRes val NotificationsOff = R.drawable.lucide_bell_off  // notifications blocked or turned off
    @DrawableRes val Buzzer = R.drawable.lucide_volume_2             // the floodgate's local buzzer
    @DrawableRes val Advanced = R.drawable.lucide_sliders_horizontal // technical settings
    @DrawableRes val Calibration = R.drawable.lucide_gauge          // probe and servo calibration
    @DrawableRes val Role = R.drawable.lucide_id_card               // an account's dashboard role
    @DrawableRes val Users = R.drawable.lucide_users                // manage people and roles
    @DrawableRes val Identifier = R.drawable.lucide_hash            // a raw id (account UID)
    @DrawableRes val Copy = R.drawable.lucide_copy                  // copy to clipboard
    @DrawableRes val SignOut = R.drawable.lucide_log_out
    @DrawableRes val Licences = R.drawable.lucide_file_text         // open-source licences
    @DrawableRes val Rising = R.drawable.lucide_trending_up         // water level rising
    @DrawableRes val Falling = R.drawable.lucide_trending_down      // water level falling
    @DrawableRes val Steady = R.drawable.lucide_move_right          // water level steady
    @DrawableRes val More = R.drawable.lucide_ellipsis_vertical     // overflow menu of secondary actions
    @DrawableRes val Updated = R.drawable.lucide_clock              // when the data was last updated
}

/**
 * A Lucide icon. Its colour always comes from [LocalContentColor]: set the colour on the surrounding content
 * (or wrap in [WithContentColor]) rather than on the icon. Sizes: [FloodGateSize.IconSmall] 16dp inline with text,
 * [FloodGateSize.Icon] 20dp in buttons and navigation, [FloodGateSize.IconLarge] 24dp standalone and status.
 */
@Composable
fun AppIcon(@DrawableRes icon: Int, contentDescription: String?, size: Dp, modifier: Modifier = Modifier) {
    Icon(painterResource(icon), contentDescription, modifier.size(size), tint = LocalContentColor.current)
}

/** Sets the content colour for icons (and text) inside [content]. */
@Composable
fun WithContentColor(color: Color, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalContentColor provides color, content = content)
}
