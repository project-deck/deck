package dev.ryly.deck.keyboard

/** One section of the emoji grid, with its sidebar bookmark icon. */
data class EmojiCategory(
    val id: String,
    val label: String,
    val icon: Int,
    val emojis: List<String>,
)

/** One visual row in the emoji grid, belonging to [categoryIndex]. */
data class EmojiRow(
    val categoryIndex: Int,
    val emojis: List<String>,
    val firstGridItemIndex: Int,
)

/**
 * Flattened layout of [EMOJI_CATEGORIES] into fixed-width rows and LazyVerticalGrid item indices,
 * so gamepad navigation and sidebar bookmarks stay in lockstep with the scrollable grid.
 */
class EmojiGridModel(val categories: List<EmojiCategory>, val cols: Int) {
    val rows: List<EmojiRow>
    private val headerGridIndices: IntArray
    private val firstRowByCategory: IntArray
    private val categoryByGridItem: IntArray

    init {
        val rowList = mutableListOf<EmojiRow>()
        val headers = IntArray(categories.size)
        val firstRows = IntArray(categories.size)
        val itemCategories = mutableListOf<Int>()
        var gridIdx = 0
        categories.forEachIndexed { catIdx, cat ->
            headers[catIdx] = gridIdx
            itemCategories.add(catIdx)
            gridIdx++
            firstRows[catIdx] = rowList.size
            for (chunk in cat.emojis.chunked(cols)) {
                rowList.add(EmojiRow(catIdx, chunk, gridIdx))
                repeat(chunk.size) { itemCategories.add(catIdx) }
                gridIdx += chunk.size
            }
        }
        rows = rowList
        headerGridIndices = headers
        firstRowByCategory = firstRows
        categoryByGridItem = itemCategories.toIntArray()
    }

    fun headerItemIndex(categoryIndex: Int): Int =
        headerGridIndices[categoryIndex.coerceIn(headerGridIndices.indices)]

    fun firstRowOf(categoryIndex: Int): Int =
        firstRowByCategory[categoryIndex.coerceIn(firstRowByCategory.indices)]

    fun gridItemIndex(row: Int, col: Int): Int {
        val r = rows[row.coerceIn(rows.indices)]
        return r.firstGridItemIndex + col.coerceIn(0, r.emojis.lastIndex)
    }

    fun categoryOfGridItem(itemIndex: Int): Int =
        categoryByGridItem[itemIndex.coerceIn(categoryByGridItem.indices)]
}

const val EMOJI_COLS = 10

val EMOJI_CATEGORIES: List<EmojiCategory> = listOf(
    EmojiCategory(
        id = "smileys",
        label = "Smileys & People",
        icon = R.drawable.ic_emoji_smileys,
        emojis = listOf(
            "😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂",
            "🙂", "🙃", "😉", "😊", "😇", "🥰", "😍", "🤩",
            "😘", "😗", "😚", "😙", "🥲", "😋", "😛", "😜",
            "🤪", "😝", "🤑", "🤗", "🤭", "🤫", "🤔", "🫡",
            "🤐", "🤨", "😐", "😑", "😶", "😏", "😒", "🙄",
            "😬", "😮‍💨", "🤥", "😌", "😔", "😪", "🤤", "😴",
            "😷", "🤒", "🤕", "🤢", "🤮", "🤧", "🥵", "🥶",
            "🥴", "😵", "🤯", "🤠", "🥳", "🥸", "😎", "🤓",
            "🧐", "😕", "🫤", "😟", "🙁", "😮", "😯", "😲",
            "😳", "🥺", "🥹", "😦", "😧", "😨", "😰", "😥",
            "😢", "😭", "😱", "😖", "😣", "😞", "😓", "😩",
            "😫", "🥱", "😤", "😡", "😠", "🤬", "😈", "👿",
            "💀", "☠️", "💩", "🤡", "👹", "👺", "👻", "👽",
            "👾", "🤖", "😺", "😸", "😹", "😻", "😼", "😽",
            "👋", "🤚", "🖐️", "✋", "🖖", "👌", "🤌", "🤏",
            "✌️", "🤞", "🤟", "🤘", "🤙", "👈", "👉", "👆",
            "👇", "☝️", "👍", "👎", "✊", "👊", "🤛", "🤜",
            "👏", "🙌", "🫶", "👐", "🤲", "🤝", "🙏", "💪",
            "👀", "🧠", "❤️", "🧡", "💛", "💚", "💙", "💜",
            "🖤", "🤍", "🤎", "💔", "💕", "💞", "💓", "💗",
            "💖", "💘", "💝", "💯", "💢", "💥", "💫", "💦",
        ),
    ),
    EmojiCategory(
        id = "animals",
        label = "Animals & Nature",
        icon = R.drawable.ic_emoji_animals,
        emojis = listOf(
            "🐶", "🐱", "🐭", "🐹", "🐰", "🦊", "🐻", "🐼",
            "🐨", "🐯", "🦁", "🐮", "🐷", "🐸", "🐵", "🙈",
            "🙉", "🙊", "🐒", "🐔", "🐧", "🐦", "🐤", "🦆",
            "🦅", "🦉", "🦇", "🐺", "🐗", "🐴", "🦄", "🐝",
            "🪱", "🐛", "🦋", "🐌", "🐞", "🐜", "🪰", "🪲",
            "🐢", "🐍", "🦎", "🦖", "🦕", "🐙", "🦑", "🦐",
            "🦞", "🦀", "🐡", "🐠", "🐟", "🐬", "🐳", "🐋",
            "🦈", "🐊", "🐅", "🐆", "🦓", "🦍", "🐘", "🦛",
            "🦏", "🐪", "🦒", "🦘", "🐃", "🐄", "🐎", "🐖",
            "🐏", "🐑", "🦙", "🐐", "🦌", "🐕", "🐈", "🐓",
            "💐", "🌸", "💮", "🌹", "🥀", "🌺", "🌻", "🌼",
            "🌷", "🌱", "🪴", "🌲", "🌳", "🌴", "🌵", "🌾",
            "🌿", "☘️", "🍀", "🍁", "🍂", "🍃", "🍄", "🌰",
            "☀️", "🌤️", "⛅", "🌥️", "☁️", "🌦️", "🌧️", "⛈️",
            "🌩️", "🌨️", "❄️", "☃️", "💨", "🌪️", "🌈", "🔥",
            "💧", "🌊", "⭐", "🌟", "✨", "⚡", "🌙", "🌍",
        ),
    ),
    EmojiCategory(
        id = "food",
        label = "Food & Drink",
        icon = R.drawable.ic_emoji_food,
        emojis = listOf(
            "🍏", "🍎", "🍐", "🍊", "🍋", "🍌", "🍉", "🍇",
            "🍓", "🫐", "🍈", "🍒", "🍑", "🥭", "🍍", "🥥",
            "🥝", "🍅", "🍆", "🥑", "🥦", "🥬", "🥒", "🌶️",
            "🫑", "🌽", "🥕", "🫒", "🧄", "🧅", "🥔", "🍠",
            "🥐", "🥯", "🍞", "🥖", "🥨", "🧀", "🥚", "🍳",
            "🧈", "🥞", "🧇", "🥓", "🥩", "🍗", "🍖", "🦴",
            "🌭", "🍔", "🍟", "🍕", "🫓", "🥪", "🥙", "🌮",
            "🌯", "🫔", "🥗", "🥘", "🍝", "🍜", "🍲", "🍛",
            "🍣", "🍱", "🥟", "🍤", "🍙", "🍚", "🍘", "🍥",
            "🍦", "🍧", "🍨", "🍩", "🍪", "🎂", "🍰", "🧁",
            "🥧", "🍫", "🍬", "🍭", "🍮", "🍯", "🍼", "🥛",
            "☕", "🫖", "🍵", "🍶", "🍾", "🍷", "🍸", "🍹",
            "🍺", "🍻", "🥂", "🥃", "🥤", "🧋", "🧃", "🧊",
        ),
    ),
    EmojiCategory(
        id = "activities",
        label = "Activities",
        icon = R.drawable.ic_emoji_activities,
        emojis = listOf(
            "⚽", "🏀", "🏈", "⚾", "🥎", "🎾", "🏐", "🏉",
            "🥏", "🎱", "🪀", "🏓", "🏸", "🏒", "🏑", "🥍",
            "🏏", "🪃", "🥅", "⛳", "🪁", "🏹", "🎣", "🤿",
            "🥊", "🥋", "🎽", "🛹", "🛼", "🛷", "⛸️", "🎿",
            "🎮", "🕹️", "🎰", "🎲", "🧩", "🧸", "🪅", "🪩",
            "♠️", "♥️", "♦️", "♣️", "♟️", "🃏", "🀄", "🎴",
            "🎭", "🎨", "🧵", "🧶", "🎤", "🎧", "🎼", "🎹",
            "🥁", "🪘", "🎷", "🎺", "🪗", "🎸", "🪕", "🎻",
            "🎬", "🎫", "🎟️", "🏆", "🥇", "🥈", "🥉", "🏅",
            "🎖️", "🎗️", "🎉", "🎊", "🎈", "🎁", "🎀", "🎆",
        ),
    ),
    EmojiCategory(
        id = "travel",
        label = "Travel & Places",
        icon = R.drawable.ic_emoji_travel,
        emojis = listOf(
            "🚗", "🚕", "🚙", "🚌", "🚎", "🏎️", "🚓", "🚑",
            "🚒", "🚐", "🛻", "🚚", "🚛", "🚜", "🏍️", "🛵",
            "🚲", "🛴", "🚨", "🚔", "🚍", "🚘", "🚖", "🚡",
            "🚠", "🚟", "🚃", "🚋", "🚞", "🚝", "🚄", "🚅",
            "🚈", "🚂", "🚆", "🚇", "🚊", "🚉", "✈️", "🛫",
            "🛬", "🛩️", "💺", "🛰️", "🚀", "🛸", "🚁", "🛶",
            "⛵", "🚤", "🛥️", "🛳️", "⛴️", "🚢", "⚓", "⛽",
            "🚧", "🚦", "🚥", "🗺️", "🗿", "🗽", "🗼", "🏰",
            "🏯", "🏟️", "🎡", "🎢", "🎠", "⛲", "⛱️", "🏖️",
            "🏝️", "🏜️", "🌋", "⛰️", "🏔️", "🗻", "🏕️", "⛺",
            "🏠", "🏡", "🏘️", "🏢", "🏣", "🏥", "🏦", "🏨",
            "🏪", "🏫", "🏬", "🏭", "🏯", "🌃", "🌆", "🌇",
        ),
    ),
    EmojiCategory(
        id = "objects",
        label = "Objects",
        icon = R.drawable.ic_emoji_objects,
        emojis = listOf(
            "⌚", "📱", "📲", "💻", "⌨️", "🖥️", "🖨️", "🖱️",
            "🖲️", "💾", "💿", "📀", "📼", "📷", "📸", "📹",
            "🎥", "📽️", "🎞️", "📞", "☎️", "📟", "📠", "📺",
            "📻", "🎙️", "🎚️", "🎛️", "🧭", "⏱️", "⏲️", "⏰",
            "🕰️", "⌛", "⏳", "📡", "🔋", "🪫", "🔌", "💡",
            "🔦", "🕯️", "🧯", "💰", "💴", "💵", "💶", "💷",
            "💸", "💳", "🪙", "💎", "⚖️", "🪜", "🧰", "🪛",
            "🔧", "🔨", "⚒️", "🛠️", "⛏️", "🪚", "🔩", "⚙️",
            "🧲", "🔫", "💣", "🧨", "🪓", "🔪", "🗡️", "⚔️",
            "🛡️", "🚬", "⚰️", "🪦", "🔮", "📿", "🧿", "💈",
            "⚗️", "🔭", "🔬", "🕳️", "🩹", "🩺", "💊", "💉",
            "🧬", "🦠", "🧫", "🧪", "🌡️", "🧹", "🪠", "🧺",
            "🧻", "🚽", "🚰", "🚿", "🛁", "🧼", "🪥", "🧽",
            "🔑", "🗝️", "🚪", "🪑", "🛋️", "🛏️", "🖼️", "🪞",
            "🛍️", "🛒", "📦", "📫", "📬", "📭", "📮", "✉️",
            "📧", "📨", "📩", "📤", "📥", "📜", "📃", "📄",
            "📑", "📊", "📈", "📉", "📆", "📅", "🗓️", "📋",
            "📁", "📂", "🗂️", "🗞️", "📰", "📓", "📔", "📒",
            "📕", "📗", "📘", "📙", "📚", "📖", "🔖", "📎",
            "🖇️", "📐", "📏", "📌", "📍", "✂️", "🖊️", "🖋️",
            "✒️", "🖌️", "🖍️", "📝", "✏️", "🔍", "🔎", "🔏",
            "🔐", "🔒", "🔓", "👓", "🕶️", "🎒", "👑", "🎩",
        ),
    ),
    EmojiCategory(
        id = "symbols",
        label = "Symbols",
        icon = R.drawable.ic_emoji_symbols,
        emojis = listOf(
            "❤️", "🩷", "🧡", "💛", "💚", "💙", "🩵", "💜",
            "🖤", "🩶", "🤍", "🤎", "💔", "❣️", "💕", "💞",
            "✅", "❌", "❎", "➕", "➖", "➗", "✖️", "♾️",
            "‼️", "⁉️", "❓", "❔", "❕", "❗", "〰️", "💱",
            "💲", "⚕️", "♻️", "⚜️", "🔱", "📛", "🔰", "⭕",
            "☑️", "✔️", "➰", "➿", "〽️", "✳️", "✴️", "❇️",
            "©️", "®️", "™️", "⬆️", "↗️", "➡️", "↘️", "⬇️",
            "↙️", "⬅️", "↖️", "↕️", "↔️", "↩️", "↪️", "⤴️",
            "⤵️", "🔃", "🔄", "🔙", "🔚", "🔛", "🔜", "🔝",
            "🔀", "🔁", "🔂", "▶️", "⏩", "⏭️", "⏯️", "◀️",
            "⏪", "⏮️", "🔼", "⏫", "🔽", "⏬", "⏸️", "⏹️",
            "⏺️", "⏏️", "🎵", "🎶", "🔇", "🔈", "🔉", "🔊",
            "🔔", "🔕", "📣", "📢", "💬", "💭", "🗯️", "♠️",
            "🔴", "🟠", "🟡", "🟢", "🔵", "🟣", "⚫", "⚪",
            "🟤", "🔺", "🔻", "🔸", "🔹", "🔶", "🔷", "🔳",
            "🔲", "▪️", "▫️", "◾", "◽", "◼️", "◻️", "⬛",
        ),
    ),
    EmojiCategory(
        id = "flags",
        label = "Flags",
        icon = R.drawable.ic_emoji_flags,
        emojis = listOf(
            "🏁", "🚩", "🎌", "🏴", "🏳️", "🏳️‍🌈", "🏳️‍⚧️", "🏴‍☠️",
            "🇺🇸", "🇬🇧", "🇨🇦", "🇦🇺", "🇳🇿", "🇮🇪", "🇩🇪", "🇫🇷",
            "🇪🇸", "🇮🇹", "🇵🇹", "🇳🇱", "🇧🇪", "🇨🇭", "🇦🇹", "🇸🇪",
            "🇳🇴", "🇩🇰", "🇫🇮", "🇮🇸", "🇵🇱", "🇨🇿", "🇬🇷", "🇺🇦",
            "🇯🇵", "🇰🇷", "🇨🇳", "🇹🇼", "🇭🇰", "🇸🇬", "🇮🇳", "🇹🇭",
            "🇻🇳", "🇵🇭", "🇮🇩", "🇲🇾", "🇧🇷", "🇲🇽", "🇦🇷", "🇨🇴",
            "🇨🇱", "🇵🇪", "🇿🇦", "🇪🇬", "🇳🇬", "🇰🇪", "🇹🇷", "🇮🇱",
        ),
    ),
)

val EMOJI_GRID = EmojiGridModel(EMOJI_CATEGORIES, EMOJI_COLS)
