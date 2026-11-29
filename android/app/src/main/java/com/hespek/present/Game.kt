package com.hespek.present

import android.content.Context

/**
 * The game layer: XP and levels, three daily quests, and badges.
 * Every healthy choice earns XP; letting a feed in earns nothing.
 */
object Game {
    // ── What you can do, and what it's worth
    enum class Act(val xp: Int, val label: String) {
        BACK(10, "Turned back"),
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

    /** Records the act, adds XP, advances quests and unlocks badges. */
    @Synchronized
    fun award(c: Context, act: Act): Reward {
        val before = xp(c)
        val day = Prefs.today()
        val ed = sp(c).edit()
        ed.putInt("act_${act.name}_$day", sp(c).getInt("act_${act.name}_$day", 0) + 1)
        ed.putInt("act_${act.name}_total", sp(c).getInt("act_${act.name}_total", 0) + 1)
        ed.commit()

        var gained = act.xp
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
        return Reward(gained, after, levelFor(before), levelFor(after), doneQuests, badges)
    }

    fun count(c: Context, act: Act, day: String? = Prefs.today()) =
        sp(c).getInt(if (day == null) "act_${act.name}_total" else "act_${act.name}_$day", 0)

    // ── Daily quests: three per day, picked from a pool by date
    data class Quest(val id: String, val emoji: String, val title: String, val acts: List<Act>, val target: Int, val xp: Int)

    private val pool = listOf(
        Quest("back3", "🛑", "Turn back 3 times", listOf(Act.BACK, Act.PLAN, Act.FOCUS_HELD, Act.BEDTIME_HELD), 3, 30),
        Quest("back5", "🏆", "Turn back 5 times", listOf(Act.BACK, Act.PLAN, Act.FOCUS_HELD, Act.BEDTIME_HELD), 5, 50),
        Quest("surf1", "🌊", "Surf one urge", listOf(Act.SURF), 1, 25),
        Quest("ground1", "🖐️", "Do a 5-4-3-2-1 grounding", listOf(Act.GROUND), 1, 20),
        Quest("plan1", "📝", "Follow one of your plans", listOf(Act.PLAN), 1, 25),
        Quest("realq", "🎲", "Do a real-world quest", listOf(Act.QUEST), 1, 20),
        Quest("makeplan", "✍️", "Write an if-then plan", listOf(Act.PLAN_MADE), 1, 20),
        Quest("mix", "✨", "Earn XP 4 different times", Act.entries, 4, 40),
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
    data class Badge(val id: String, val emoji: String, val title: String, val how: String)

    val BADGES = listOf(
        Badge("first", "🌱", "First step", "Turn back once"),
        Badge("ten", "🔟", "Ten no-thanks", "Turn back 10 times"),
        Badge("hundred", "💯", "Century", "Turn back 100 times"),
        Badge("streak3", "🔥", "On a roll", "3-day streak"),
        Badge("streak7", "🗓️", "Full week", "7-day streak"),
        Badge("streak30", "👑", "Month of presence", "30-day streak"),
        Badge("surfer", "🏄", "Surfer", "Surf 5 urges"),
        Badge("planner", "🧭", "Planner", "Write 3 if-then plans"),
        Badge("grounded", "🌳", "Rooted", "Ground yourself 5 times"),
        Badge("questor", "🗺️", "Adventurer", "Complete 10 daily quests"),
        Badge("diet", "🥗", "Clean diet", "Finish the phone-diet checklist"),
        Badge("level5", "⭐", "Level 5", "Reach level 5"),
        Badge("level10", "🌟", "Level 10", "Reach level 10"),
        Badge("night", "🌙", "Sleep champion", "Choose sleep 5 times"),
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
