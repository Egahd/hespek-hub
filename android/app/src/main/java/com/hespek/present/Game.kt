package com.hespek.present

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MilitaryTech
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Surfing
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * The game layer: XP and levels, three daily quests, and badges.
 * Every healthy choice earns XP; letting a feed in earns nothing.
 */
object Game {
    // ── What you can do, and what it's worth
    enum class Act(val xp: Int, val label: String) {
        BACK(10, "Planted in your garden"),
        PLAN(15, "Followed your plan"),
        SURF(20, "Surfed an urge"),
        GROUND(15, "Grounded yourself"),
        QUEST(10, "Took a real-world quest"),
        PLAN_MADE(10, "Made an if-then plan"),
        FOCUS_HELD(15, "Kept your focus"),
        BEDTIME_HELD(15, "Chose sleep"),
    }

    data class Reward(
        val xp: Int,
        val note: String?,
        val totalXp: Int,
        val levelBefore: Int,
        val levelAfter: Int,
        val quests: List<Quest>,
        val badges: List<Badge>,
    ) {
        val leveledUp get() = levelAfter > levelBefore
    }

    private fun sp(c: Context) = c.getSharedPreferences("present", Context.MODE_PRIVATE)

    fun xp(c: Context) = sp(c).getInt("xp", 0)

    // Level n starts at 25·n·(n−1) XP: 0, 50, 150, 300, 500, 750…
    fun levelFor(xp: Int): Int {
        var n = 1
        while (xpForLevel(n + 1) <= xp) n++
        return n
    }
    fun xpForLevel(n: Int) = 25 * n * (n - 1)
    fun level(c: Context) = levelFor(xp(c))

    /** Progress inside the current level, 0..1, plus XP still needed. */
    fun levelProgress(c: Context): Pair<Float, Int> {
        val x = xp(c)
        val l = levelFor(x)
        val a = xpForLevel(l)
        val b = xpForLevel(l + 1)
        return (x - a).toFloat() / (b - a) to (b - x)
    }

    val TITLES = listOf(
        "Scroller", "Noticer", "Pauser", "Chooser", "Surfer", "Grounded", "Present",
        "Focused", "Free", "Unhooked", "Zen", "Legend",
    )
    fun title(level: Int) = TITLES[(level - 1).coerceIn(0, TITLES.lastIndex)]

    // ── Anti-farming rules: XP should reward real resistance, not opening an app on purpose.
    private val TURN_BACKS = setOf(Act.BACK, Act.PLAN, Act.FOCUS_HELD, Act.BEDTIME_HELD)
    private const val SAME_APP_COOLDOWN_MS = 10 * 60_000L   // repeat turn-backs on one app
    private const val TURN_BACK_XP_PER_HOUR = 60            // hourly cap for turn-back XP
    private const val REPEAT_XP = 2                         // small thanks for a quick repeat
    private const val TOOL_FULL_PER_DAY = 3                 // surf/ground/quest/plan: full XP 3×/day

    /** XP for this act after the anti-farming rules, whether it counts for quests, and why. */
    private fun rules(c: Context, act: Act, pkg: String?): Triple<Int, Boolean, String?> {
        val now = System.currentTimeMillis()
        val p = sp(c)
        if (act in TURN_BACKS) {
            val key = "last_tb_${pkg ?: "any"}"
            val last = p.getLong(key, 0L)
            p.edit().putLong(key, now).apply()
            // Hourly budget
            val hour = now / 3_600_000L
            val used = if (p.getLong("tb_hour", -1L) == hour) p.getInt("tb_hour_xp", 0) else 0
            if (now - last < SAME_APP_COOLDOWN_MS) {
                val xp = REPEAT_XP.coerceAtMost(TURN_BACK_XP_PER_HOUR - used).coerceAtLeast(0)
                p.edit().putLong("tb_hour", hour).putInt("tb_hour_xp", used + xp).apply()
                return Triple(xp, false, "Quick repeat on the same app: small XP. The habit is tugging; you held.")
            }
            if (used >= TURN_BACK_XP_PER_HOUR) {
                return Triple(0, false, "Hourly XP limit reached. Still a win, it just doesn't score more right now.")
            }
            val xp = act.xp.coerceAtMost(TURN_BACK_XP_PER_HOUR - used)
            p.edit().putLong("tb_hour", hour).putInt("tb_hour_xp", used + xp).apply()
            return Triple(xp, true, null)
        }
        val n = p.getInt("act_${act.name}_${Prefs.today()}", 0)   // before this one
        return if (n < TOOL_FULL_PER_DAY) Triple(act.xp, true, null)
        else Triple(0, true, "You've had today's XP for this; doing it again is still good for you.")
    }

    /**
     * Records the act, adds XP (after anti-farming rules), advances quests and unlocks badges.
     * [pkg] is the app you turned back from, if any.
     */
    @Synchronized
    fun award(c: Context, act: Act, pkg: String? = null): Reward {
        val before = xp(c)
        val day = Prefs.today()
        val (base, counts, note) = rules(c, act, pkg)
        if (counts) {
            val ed = sp(c).edit()
            ed.putInt("act_${act.name}_$day", sp(c).getInt("act_${act.name}_$day", 0) + 1)
            ed.putInt("act_${act.name}_total", sp(c).getInt("act_${act.name}_total", 0) + 1)
            ed.commit()
        }

        var gained = base
        val doneQuests = mutableListOf<Quest>()
        for (q in todaysQuests()) {
            val key = "qdone_${q.id}_$day"
            if (!sp(c).getBoolean(key, false) && questProgress(c, q) >= q.target) {
                sp(c).edit().putBoolean(key, true).commit()
                gained += q.xp
                doneQuests += q
            }
        }
        val after = before + gained
        sp(c).edit().putInt("xp", after).commit()
        val badges = checkBadges(c)
        PresenceWidget.refresh(c)
        return Reward(gained, note, after, levelFor(before), levelFor(after), doneQuests, badges)
    }

    fun count(c: Context, act: Act, day: String? = Prefs.today()) =
        sp(c).getInt(if (day == null) "act_${act.name}_total" else "act_${act.name}_$day", 0)

    // ── Daily quests: three per day, picked from a pool by date
    data class Quest(val id: String, val icon: ImageVector, val title: String, val acts: List<Act>, val target: Int, val xp: Int)

    private val pool = listOf(
        Quest("back3", Icons.Rounded.Block, "Turn back 3 times", listOf(Act.BACK, Act.PLAN, Act.FOCUS_HELD, Act.BEDTIME_HELD), 3, 30),
        Quest("back5", Icons.Rounded.EmojiEvents, "Turn back 5 times", listOf(Act.BACK, Act.PLAN, Act.FOCUS_HELD, Act.BEDTIME_HELD), 5, 50),
        Quest("surf1", Icons.Rounded.Waves, "Surf one urge", listOf(Act.SURF), 1, 25),
        Quest("ground1", Icons.Rounded.SelfImprovement, "Do a 5-4-3-2-1 grounding", listOf(Act.GROUND), 1, 20),
        Quest("plan1", Icons.Rounded.Checklist, "Follow one of your plans", listOf(Act.PLAN), 1, 25),
        Quest("realq", Icons.Rounded.Casino, "Do a real-world quest", listOf(Act.QUEST), 1, 20),
        Quest("makeplan", Icons.Rounded.EditNote, "Write an if-then plan", listOf(Act.PLAN_MADE), 1, 20),
        Quest("mix", Icons.Rounded.AutoAwesome, "Earn XP 4 different times", Act.entries, 4, 40),
    )

    fun todaysQuests(): List<Quest> {
        val seed = Prefs.today().toLong()
        val rnd = java.util.Random(seed)
        // Always one "turn back" quest, plus two others.
        val back = if (rnd.nextBoolean()) pool[0] else pool[1]
        val others = pool.drop(2).shuffled(rnd).take(2)
        return listOf(back) + others
    }

    fun questProgress(c: Context, q: Quest) = q.acts.sumOf { count(c, it) }
    fun questDone(c: Context, q: Quest) = sp(c).getBoolean("qdone_${q.id}_${Prefs.today()}", false)

    // ── Badges
    data class Badge(val id: String, val icon: ImageVector, val title: String, val how: String)

    val BADGES = listOf(
        Badge("first", Icons.Rounded.Spa, "First step", "Turn back once"),
        Badge("ten", Icons.Rounded.Bolt, "Ten no-thanks", "Turn back 10 times"),
        Badge("hundred", Icons.Rounded.WorkspacePremium, "Century", "Turn back 100 times"),
        Badge("streak3", Icons.Rounded.LocalFireDepartment, "On a roll", "3-day streak"),
        Badge("streak7", Icons.Rounded.CalendarMonth, "Full week", "7-day streak"),
        Badge("streak30", Icons.Rounded.MilitaryTech, "Month of presence", "30-day streak"),
        Badge("surfer", Icons.Rounded.Surfing, "Surfer", "Surf 5 urges"),
        Badge("planner", Icons.Rounded.Explore, "Planner", "Write 3 if-then plans"),
        Badge("grounded", Icons.Rounded.Park, "Rooted", "Ground yourself 5 times"),
        Badge("questor", Icons.Rounded.Map, "Adventurer", "Complete 10 daily quests"),
        Badge("diet", Icons.Rounded.Contrast, "Clean diet", "Finish the phone-diet checklist"),
        Badge("level5", Icons.Rounded.Star, "Level 5", "Reach level 5"),
        Badge("level10", Icons.Rounded.AutoAwesome, "Level 10", "Reach level 10"),
        Badge("night", Icons.Rounded.Bedtime, "Sleep champion", "Choose sleep 5 times"),
    )

    private fun earned(c: Context, id: String): Boolean {
        val back = count(c, Act.BACK, null) + count(c, Act.PLAN, null) +
            count(c, Act.FOCUS_HELD, null) + count(c, Act.BEDTIME_HELD, null)
        return when (id) {
            "first" -> back >= 1
            "ten" -> back >= 10
            "hundred" -> back >= 100
            "streak3" -> Prefs.streak(c) >= 3
            "streak7" -> Prefs.streak(c) >= 7
            "streak30" -> Prefs.streak(c) >= 30
            "surfer" -> count(c, Act.SURF, null) >= 5
            "planner" -> Prefs.plans(c).size >= 3
            "grounded" -> count(c, Act.GROUND, null) >= 5
            "questor" -> sp(c).all.keys.count { it.startsWith("qdone_") } >= 10
            "diet" -> listOf("gray", "home", "bedroom").all { Prefs.checked(c, it) }
            "level5" -> level(c) >= 5
            "level10" -> level(c) >= 10
            "night" -> count(c, Act.BEDTIME_HELD, null) >= 5
            else -> false
        }
    }

    fun unlocked(c: Context, id: String) = sp(c).getBoolean("badge_$id", false)

    /** Unlocks anything newly earned and returns it. */
    fun checkBadges(c: Context): List<Badge> {
        val fresh = BADGES.filter { !unlocked(c, it.id) && earned(c, it.id) }
        if (fresh.isNotEmpty()) {
            val ed = sp(c).edit()
            fresh.forEach { ed.putBoolean("badge_${it.id}", true) }
            ed.commit()
        }
        return fresh
    }
}
