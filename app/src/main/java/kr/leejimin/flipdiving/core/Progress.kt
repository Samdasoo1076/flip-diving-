package kr.leejimin.flipdiving.core

enum class BuyResult { OK, ALREADY_OWNED, NOT_ENOUGH_COINS, UNKNOWN }

data class RoundRecord(
    val map: MapId,
    val score: Int,
    val flips: Int,
    val entry: String,
    val at: Long,
)

/** Everything the player owns, buys and records. Persisted through [ProgressCodec]. */
class Progress {
    var coins: Int = 320
    var bestScore: Int = 0
    var totalRuns: Int = 0
    var totalDives: Int = 0
    var totalCoinsEarned: Int = 0
    var soundOn: Boolean = true
    var tutorialSeen: Boolean = false
    var selectedDiver: DiverId = DiverId.ROOKIE
    var selectedMap: MapId = MapId.CLIFF
    var selectedTrick: String = kr.leejimin.flipdiving.core.TrickKind.FRONT.id

    val unlockedDivers: MutableSet<DiverId> = linkedSetOf(DiverId.ROOKIE)
    val unlockedMaps: MutableSet<MapId> = linkedSetOf(MapId.CLIFF)
    val unlockedTricks: MutableSet<String> = linkedSetOf(Tricks.FRONT_FLIP)
    val bestByMap: MutableMap<MapId, Int> = linkedMapOf()
    val records: MutableList<RoundRecord> = mutableListOf()

    val diverSpec: DiverSpec get() = Divers.of(selectedDiver)
    val mapSpec: MapSpec get() = Maps.of(selectedMap)

    fun buyDiver(id: DiverId): BuyResult {
        val spec = Divers.of(id)
        if (id in unlockedDivers) return BuyResult.ALREADY_OWNED
        if (coins < spec.price) return BuyResult.NOT_ENOUGH_COINS
        coins -= spec.price
        unlockedDivers += id
        selectedDiver = id
        return BuyResult.OK
    }

    fun buyMap(id: MapId): BuyResult {
        val spec = Maps.of(id)
        if (id in unlockedMaps) return BuyResult.ALREADY_OWNED
        if (coins < spec.price) return BuyResult.NOT_ENOUGH_COINS
        coins -= spec.price
        unlockedMaps += id
        selectedMap = id
        return BuyResult.OK
    }

    fun selectDiver(id: DiverId): Boolean {
        if (id !in unlockedDivers) return false
        selectedDiver = id
        return true
    }

    fun selectMap(id: MapId): Boolean {
        if (id !in unlockedMaps) return false
        selectedMap = id
        return true
    }

    fun addTrick(id: String): Boolean {
        if (id in unlockedTricks) return false
        unlockedTricks += id
        return true
    }

    fun recordRun(map: MapId, score: Int, flips: Int, entry: String, at: Long = 0L) {
        totalRuns++
        if (score > bestScore) bestScore = score
        val previous = bestByMap[map] ?: 0
        if (score > previous) bestByMap[map] = score
        records.add(0, RoundRecord(map, score, flips, entry, at))
        while (records.size > 12) records.removeAt(records.size - 1)
    }

    fun bestScoreFor(map: MapId): Int = bestByMap[map] ?: 0

    fun reset() {
        coins = 320
        bestScore = 0
        totalRuns = 0
        totalDives = 0
        totalCoinsEarned = 0
        soundOn = true
        tutorialSeen = false
        selectedDiver = DiverId.ROOKIE
        selectedMap = MapId.CLIFF
        selectedTrick = TrickKind.FRONT.id
        unlockedDivers.clear(); unlockedDivers += DiverId.ROOKIE
        unlockedMaps.clear(); unlockedMaps += MapId.CLIFF
        unlockedTricks.clear(); unlockedTricks += Tricks.FRONT_FLIP
        bestByMap.clear()
        records.clear()
    }
}

/** Stable text encoding for SharedPreferences (no JSON dependency, easy to unit test). */
object ProgressCodec {
    fun encode(p: Progress): Map<String, String> = mapOf(
        "coins" to p.coins.toString(),
        "best" to p.bestScore.toString(),
        "runs" to p.totalRuns.toString(),
        "dives" to p.totalDives.toString(),
        "earned" to p.totalCoinsEarned.toString(),
        "sound" to if (p.soundOn) "1" else "0",
        "tutorial" to if (p.tutorialSeen) "1" else "0",
        "diver" to p.selectedDiver.key,
        "map" to p.selectedMap.key,
        "trick" to p.selectedTrick,
        "unlockedDivers" to p.unlockedDivers.joinToString(",") { it.key },
        "unlockedMaps" to p.unlockedMaps.joinToString(",") { it.key },
        "unlockedTricks" to p.unlockedTricks.joinToString(","),
        "bestByMap" to p.bestByMap.entries.joinToString(",") { "${it.key.key}:${it.value}" },
        "records" to p.records.joinToString("|") { "${it.map.key}:${it.score}:${it.flips}:${it.at}" },
    )

    fun decode(values: Map<String, String>): Progress {
        val p = Progress()
        values["coins"]?.toIntOrNull()?.let { p.coins = it }
        values["best"]?.toIntOrNull()?.let { p.bestScore = it }
        values["runs"]?.toIntOrNull()?.let { p.totalRuns = it }
        values["dives"]?.toIntOrNull()?.let { p.totalDives = it }
        values["earned"]?.toIntOrNull()?.let { p.totalCoinsEarned = it }
        values["sound"]?.let { p.soundOn = it != "0" }
        values["tutorial"]?.let { p.tutorialSeen = it == "1" }

        values["unlockedDivers"]?.split(',')?.forEach { key ->
            Divers.all.firstOrNull { it.id.key == key.trim() }?.let { p.unlockedDivers += it.id }
        }
        values["unlockedMaps"]?.split(',')?.forEach { key ->
            Maps.all.firstOrNull { it.id.key == key.trim() }?.let { p.unlockedMaps += it.id }
        }
        values["unlockedTricks"]?.split(',')?.forEach { key ->
            if (key.isNotBlank() && Tricks.all.any { it.id == key.trim() }) p.unlockedTricks += key.trim()
        }
        values["bestByMap"]?.split(',')?.forEach { entry ->
            val parts = entry.split(':')
            if (parts.size == 2) {
                Maps.all.firstOrNull { it.id.key == parts[0] }?.let {
                    parts[1].toIntOrNull()?.let { score -> p.bestByMap[it.id] = score }
                }
            }
        }
        values["records"]?.split('|')?.forEach { entry ->
            val parts = entry.split(':')
            if (parts.size >= 4) {
                val map = Maps.all.firstOrNull { it.id.key == parts[0] }
                val score = parts[1].toIntOrNull()
                val flips = parts[2].toIntOrNull()
                val at = parts[3].toLongOrNull()
                if (map != null && score != null && flips != null && at != null) {
                    p.records += RoundRecord(map.id, score, flips, "", at)
                }
            }
        }

        values["diver"]?.let { key -> Divers.all.firstOrNull { it.id.key == key }?.let { p.selectedDiver = it.id } }
        values["map"]?.let { key -> Maps.all.firstOrNull { it.id.key == key }?.let { p.selectedMap = it.id } }
        values["trick"]?.let { key -> p.selectedTrick = key }
        if (p.selectedDiver !in p.unlockedDivers) p.selectedDiver = DiverId.ROOKIE
        if (p.selectedMap !in p.unlockedMaps) p.selectedMap = MapId.CLIFF
        p.coins = p.coins.coerceAtLeast(0)
        return p
    }
}
