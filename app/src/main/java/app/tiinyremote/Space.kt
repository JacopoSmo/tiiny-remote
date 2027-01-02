package app.tiinyremote

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The app's distances, all in this one place (5.8.79). Before, each page wrote its own numbers (margins of 16, 12 and
 * 10; gaps of 4, 6, 8, 10 and 12), so the pages drifted apart. Every page, card and row takes them from here now; the
 * build refuses a distance written as a loose number (.github/scripts/spacing.py).
 *
 * One set per layout: the tall one, and the square one (Settings → Display → Layout), which is a step tighter. They
 * are in dp, so "Size of everything" scales them with the rest.
 */
data class Spaces(
    /** A page's margin to the edge of the screen. */
    val page: Dp,
    /** A card's or window's own margin around what it holds. */
    val card: Dp,
    /** Between two controls: side by side, and between the rows they wrap into. */
    val gap: Dp,
    /** Between lines that belong together: a title and its note, a label and its value. */
    val tight: Dp,
    /** Between two sections or cards. */
    val section: Dp,
)

/**
 * The app's corners: three steps and a pill (5.9.5; until then 2, 4, 6, 8, 10 and 12). Like the sizes below, a loose number
 * elsewhere fails the build (.github/scripts/sizes.py).
 */
object Corner {
    /** What stands on or in something: an image, a label, a block of code, a row of buttons. */
    val ITEM: Dp = 8.dp

    /** Thin bars and small frames. */
    val bar = RoundedCornerShape(4.dp)
    val item = RoundedCornerShape(ITEM)

    /** What is a card or a message of its own. */
    val card = RoundedCornerShape(12.dp)
    val pill = RoundedCornerShape(50)
}

/** How high something may get before it scrolls (5.9.5: three steps; a window or menu stays within the screen anyway). */
object Most {
    /** A box to write in. */
    val box: Dp = 160.dp

    /** One part among others: an image above its settings, a list inside a longer window. */
    val part: Dp = 280.dp

    /** A list that is the window's main part, or a large image. */
    val list: Dp = 420.dp

    /** A whole window's text, or a menu. */
    val window: Dp = 560.dp
}

/** The turning ring: in a line of text, or ([big]) where a button else stands (5.9.5: two sizes of five). */
@Composable
fun Ring(modifier: Modifier = Modifier, big: Boolean = false) =
    CircularProgressIndicator(modifier.size(if (big) 24.dp else 16.dp), strokeWidth = 2.dp)

/** Fixed-width text to read: the log's lines and a block of code. */
val Typography.fixed: TextStyle get() = bodyMedium.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp)

/** A sign that is a button by itself. */
val Typography.sign: TextStyle get() = bodyMedium.copy(fontSize = 20.sp)

/** A sign that stands for a whole page or step. */
val Typography.signBig: TextStyle get() = bodyMedium.copy(fontSize = 30.sp)

object Space {
    val TALL = Spaces(page = 12.dp, card = 12.dp, gap = 8.dp, tight = 4.dp, section = 12.dp)
    val SQUARE = Spaces(page = 8.dp, card = 10.dp, gap = 6.dp, tight = 4.dp, section = 10.dp)

    /** The square layout is on. Set by the app's root; a state, so every distance follows a change at once. */
    var compact by mutableStateOf(false)

    fun of(compact: Boolean) = if (compact) SQUARE else TALL

    val page: Dp get() = of(compact).page
    val card: Dp get() = of(compact).card
    val gap: Dp get() = of(compact).gap
    val tight: Dp get() = of(compact).tight
    val section: Dp get() = of(compact).section

    /**
     * The smallest room a control takes, whatever it draws. Android's design library reserves 48 for every control,
     * which put an empty band between wrapped rows of chips (a chip draws 32) and around every switch, tick and text
     * button. 32 is a chip's own height: nothing is reserved beyond what is drawn, and a tick box or a round choice
     * (drawn 20) still gets 32 to hit.
     */
    val TOUCH: Dp = 32.dp
}
