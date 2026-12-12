package ai.hypertask.calorie.data

/**
 * Bodies exactly as the Worker writes them: `dayTotals` spread first, then `timezone` and
 * `entries` (src/app-api.ts `dayAt`), entries with every ENTRY_COLUMNS field (src/db.ts), and the
 * week summary from the `days` helper. Null macros are how D1 returns an entry added without them.
 */
object WorkerPayloads {
    const val DAY =
        """{"day":{"date":"2026-12-12","goal_kcal":2000,"consumed_kcal":730,"remaining_kcal":1270,""" +
            """"protein_g":41.5,"carbs_g":92,"fat_g":28,"timezone":"Europe/London","entries":[""" +
            """{"id":7,"eaten_at":"2026-12-12T12:41:00.000Z","local_date":"2026-12-12","name":"Chicken salad",""" +
            """"kcal":420,"protein_g":38.5,"carbs_g":12,"fat_g":21,"portion_text":"1 bowl","source":"mcp",""" +
            """"client_name":"Claude"},""" +
            """{"id":3,"eaten_at":"2026-12-12T07:40:00.000Z","local_date":"2026-12-12",""" +
            """"name":"Porridge with banana",""" +
            """"kcal":310,"protein_g":null,"carbs_g":null,"fat_g":null,"portion_text":null,"source":"app",""" +
            """"client_name":"Android"}]}}"""

    const val EMPTY_DAY =
        """{"day":{"date":"2026-12-11","goal_kcal":2000,"consumed_kcal":0,"remaining_kcal":2000,""" +
            """"protein_g":0,"carbs_g":0,"fat_g":0,"timezone":"Europe/London","entries":[]}}"""

    const val DAYS =
        """{"timezone":"Europe/London","goal_kcal":2000,"days":[""" +
            """{"date":"2026-12-06","consumed_kcal":0,"remaining_kcal":2000,"entry_count":0},""" +
            """{"date":"2026-12-07","consumed_kcal":1980,"remaining_kcal":20,"entry_count":4},""" +
            """{"date":"2026-12-08","consumed_kcal":2050,"remaining_kcal":-50,"entry_count":3},""" +
            """{"date":"2026-12-09","consumed_kcal":2400,"remaining_kcal":-400,"entry_count":5},""" +
            """{"date":"2026-12-10","consumed_kcal":1200,"remaining_kcal":800,"entry_count":2},""" +
            """{"date":"2026-12-11","consumed_kcal":650,"remaining_kcal":1350,"entry_count":1},""" +
            """{"date":"2026-12-12","consumed_kcal":730,"remaining_kcal":1270,"entry_count":2}]}"""

    const val MUTATION =
        """{"day":{"date":"2026-12-12","goal_kcal":2000,"consumed_kcal":820,"remaining_kcal":1180,""" +
            """"protein_g":41.5,"carbs_g":92,"fat_g":28,"timezone":"Europe/London","entries":[]},""" +
            """"entry":{"id":9,"eaten_at":"2026-12-12T15:02:11.123Z","local_date":"2026-12-12",""" +
            """"name":"Toast, wholemeal","kcal":90,"protein_g":null,"carbs_g":null,"fat_g":null,""" +
            """"portion_text":"1 slice","source":"app","client_name":"Android"}}"""
}
