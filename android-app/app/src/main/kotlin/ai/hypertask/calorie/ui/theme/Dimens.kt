@file:Suppress("ktlint:standard:property-naming")

package ai.hypertask.calorie.ui.theme

import androidx.compose.ui.unit.dp

/** Spacing and sizes. Named once here so the screens carry no bare numbers. */
object Dimens {
    val Hairline = 1.dp
    val Xs = 4.dp
    val Sm = 8.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 24.dp
    val Xxl = 32.dp
    val ScreenPadding = 20.dp
    val CardRadius = 20.dp
    val PillRadius = 16.dp
    val BadgeRadius = 6.dp
    val BadgePaddingH = 6.dp
    val BadgePaddingV = 2.dp
    val PillWidth = 44.dp
    val PillHeight = 64.dp
    val StatusDot = 6.dp
    val ProgressHeight = 8.dp
    val MacroBarHeight = 4.dp
    val MacroLabelWidth = 56.dp
    val MacroValueWidth = 52.dp
    val RowHeight = 64.dp
    val TimeColumn = 48.dp
    val SheetBottomPadding = 32.dp
    val FormWidth = 420.dp
    val ProgressStroke = 2.dp
    val ButtonProgress = 18.dp
    val FabClearance = 96.dp
}

/** Grams shown on the macro bars at full width: a day's protein, carbs and fat rarely pass these. */
object MacroScale {
    const val PROTEIN_G = 150.0
    const val CARBS_G = 300.0
    const val FAT_G = 100.0
}
