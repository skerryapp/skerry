package dev.nfckey.applock

import kotlin.random.Random

/**
 * Picks what the pause before an app shows: something else to do. Your own ideas come first, and those that come with the app
 * turn up in between. It remembers what it showed only in memory, so there is nothing to count.
 */
class Ideas(private val random: Random = Random) {
    private var last: String? = null
    /** Those that haven't had their turn yet, so that all of them come by before one comes back. */
    private val waiting = ArrayDeque<String>()

    fun next(own: List<String>): String {
        // Never the same one twice in a row, so with a single idea of your own it's yours every other time at most.
        val yours = own - setOfNotNull(last)
        val pick = if (yours.isNotEmpty() && random.nextInt(OWN_OF) > 0) yours.random(random) else {
            if (waiting.isEmpty()) waiting += (ALL - setOfNotNull(last)).shuffled(random)
            waiting.removeFirst()
        }
        return pick.also { last = it }
    }

    companion object {
        /** All but one in this many are your own, once you wrote enough of them. */
        const val OWN_OF = 4

        /** Short, for right away, without the phone, and for anyone: not everybody has a garden, a pet or good knees. No promises about your health. */
        val ALL = listOf(
            // For yourself
            "Drink a glass of water", "Make a cup of tea", "Eat a piece of fruit", "Stretch your arms", "Roll your shoulders",
            "Take five slow breaths", "Close your eyes for a minute", "Do nothing for a minute", "Wash your face", "Brush your hair",
            "Put on some hand cream", "Put on warm socks", "Sit somewhere more comfortable", "Move to another chair", "Get up and walk around the room",
            "Hum your favorite song", "Sing something out loud", "Dance to a song in your head", "Smile at yourself in the mirror", "Say something kind to yourself",
            // Look and listen
            "Look out of the window", "Watch the clouds", "Look for the moon", "Step outside", "Feel the air on your face",
            "Go for a short walk", "Listen for the farthest sound", "Count the sounds you hear", "Find five blue things", "Look at a picture on your wall",
            "Notice what you smell", "Watch the light in the room", "Look for a bird", "Look closely at a leaf", "Open a window",
            // Around the house
            "Tidy one small thing", "Make your bed", "Wash one cup", "Water a plant", "Clear one corner of a table",
            "Put away three things", "Fold some clothes", "Empty a small bin", "Wipe the kitchen counter", "Sort one drawer",
            "Match some socks", "Wipe your glasses or a mirror", "Straighten a shelf", "Set the table nicely", "Empty your bag or pockets",
            "Throw away one thing you don't need", "Pick something to give away", "Lay out tomorrow's clothes", "Fix one small thing", "Shake out a blanket",
            // On paper
            "Read a few pages", "Read a poem", "Write down one thought", "Write down three good things", "Write a postcard",
            "Write a thank-you note", "Draw what's in front of you", "Doodle on some paper", "Draw a map of your street", "Plan a meal",
            "Write a shopping list", "Write down a memory", "Write down a wish", "Make a list of places to see", "Write a letter to your future self",
            "Do a puzzle on paper", "Fold a paper boat", "Look something up in a book", "Copy out a line you love", "Write today's date beautifully",
            // For your head and hands
            "Try to remember a dream", "Learn a line by heart", "Count backward from 50", "Think of a word for every letter", "Remember your first home",
            "Plan something to look forward to", "Think of a good question", "Make up a short story", "Practice something you're learning", "Play an instrument, or tap a rhythm",
            "Shuffle a deck of cards", "Balance a pen on your finger", "Try writing with your other hand", "Look through old photos on paper", "Start something you've put off",
            // With others
            "Say hello to someone nearby", "Ask someone how their day was", "Tell someone a joke", "Give someone a compliment", "Offer someone a drink",
            "Do someone a small favor", "Think of someone you miss", "Plan a surprise for someone", "Remember a kind thing someone did", "Ask someone for a story",
        )
    }
}
