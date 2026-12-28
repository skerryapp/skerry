package dev.nfckey.applock

import kotlin.random.Random

/**
 * Picks what the pause before an app shows: something else to do. A new idea of your own comes first. After that yours
 * turn up now and then, between those that come with the app. It remembers what it showed only in memory, so there is nothing to count.
 */
class Ideas(private val random: Random = Random) {
    private var last: String? = null
    /** Those that haven't had their turn yet, so that all of them come by before one comes back. */
    private val waiting = ArrayDeque<String>()
    private val yours = ArrayDeque<String>()

    /** [new] are those of your [own] that were never shown. */
    fun next(own: List<String>, new: List<String> = emptyList()): String {
        yours.retainAll(own.toSet())
        val pick = new.firstOrNull() ?: if (own.any { it != last } && random.nextInt(OWN_OF) == 0) yours.turn(own) else waiting.turn(ALL)
        yours -= pick
        return pick.also { last = it }
    }

    /** Never the same one twice in a row. */
    private fun ArrayDeque<String>.turn(all: List<String>): String {
        if (none { it != last }) { clear(); addAll((all - setOfNotNull(last)).shuffled(random)) }
        return first { it != last }.also { remove(it) }
    }

    companion object {
        /** One in this many is your own. */
        const val OWN_OF = 4

        /** Short, for right away, without the phone, and for anyone: not everybody has a garden, a pet or good knees. No promises about your health. */
        val ALL = listOf(
            // For yourself
            "Drink a glass of water", "Make a cup of tea", "Eat a piece of fruit", "Stretch your arms", "Roll your shoulders",
            "Take five slow breaths", "Close your eyes for a minute", "Do nothing for a minute", "Wash your face", "Brush your hair",
            "Put on some hand cream", "Put on warm socks", "Sit somewhere more comfortable", "Move to another chair", "Get up and walk around the room",
            "Hum your favorite song", "Sing something out loud", "Dance to a song in your head", "Smile at yourself in the mirror", "Say something kind to yourself",
            "Rest your eyes on something green", "Splash some cold water on your wrists", "Loosen your jaw", "Wiggle your toes", "Circle your ankles",
            "Stretch your fingers one by one", "Yawn, loudly", "Rub your hands until they're warm", "Put your feet up", "Sit up straight for a moment",
            "Have a small snack at the table", "Drink something warm, slowly", "File or trim a nail", "Put on a sweater you love", "Take off your shoes",
            "Massage your own hand", "Breathe out for as long as you can", "Whistle a tune", "Make a silly face", "Laugh at an old joke",
            "Wrap yourself in a blanket", "Try a new way to tie your hair or scarf", "Give yourself a hug", "Change into something comfortable", "Congratulate yourself on something small",
            // Look and listen
            "Look out of the window", "Watch the clouds", "Look for the moon", "Step outside", "Feel the air on your face",
            "Go for a short walk", "Listen for the farthest sound", "Count the sounds you hear", "Find five blue things", "Look at a picture on your wall",
            "Notice what you smell", "Watch the light in the room", "Look for a bird", "Look closely at a leaf", "Open a window",
            "Look at the sky", "Find the first star", "Watch the rain, or the wind in a tree", "Find something older than you", "Find five round things",
            "Find three things made of wood", "Look at the ceiling", "Look at your hands", "Study a stamp or a coin", "Find the smallest thing in the room",
            "Notice three colors outside", "Watch people pass by", "Listen to a clock", "Listen to your own breathing", "Listen for a bird",
            "Guess the time, then check a clock", "Guess the temperature outside", "Look for a face in the clouds", "Look for your shadow", "Smell a spice from the kitchen",
            "Touch three different fabrics", "Look at a map on paper", "Look at the back of something you own", "Watch a candle for a minute", "See which way the wind blows",
            // Around the house
            "Tidy one small thing", "Make your bed", "Wash one cup", "Water a plant", "Clear one corner of a table",
            "Put away three things", "Fold some clothes", "Empty a small bin", "Wipe the kitchen counter", "Sort one drawer",
            "Match some socks", "Wipe your glasses or a mirror", "Straighten a shelf", "Set the table nicely", "Empty your bag or pockets",
            "Throw away one thing you don't need", "Pick something to give away", "Lay out tomorrow's clothes", "Fix one small thing", "Shake out a blanket",
            "Water the thirstiest plant", "Dust one shelf", "Wipe a light switch", "Sweep one corner", "Wash your water bottle",
            "Clean your keys", "Wind up a loose cable", "Sharpen a pencil", "Test which pens still work", "Put a book back in its place",
            "Hang up a coat", "Pair up your shoes", "Fluff the cushions", "Turn a plant toward the light", "Change a towel",
            "Refill the salt or the soap", "Check what's in the back of the fridge", "Throw out something that's past its date", "Wipe the door handle", "Clear out your wallet",
            "Recycle some old paper", "Put a picture straight", "Rinse the sink", "Put fresh water in a vase", "Air out a room",
            "Take out the trash", "Put one thing back where it lives", "Get a head start on dinner", "Fill a bowl with fruit", "Make your bag ready for tomorrow",
            // On paper
            "Read a few pages", "Read a poem", "Write down one thought", "Write down three good things", "Write a postcard",
            "Write a thank-you note", "Draw what's in front of you", "Doodle on some paper", "Draw a map of your street", "Plan a meal",
            "Write a shopping list", "Write down a memory", "Write down a wish", "Make a list of places to see", "Write a letter to your future self",
            "Do a puzzle on paper", "Fold a paper boat", "Look something up in a book", "Copy out a line you love", "Write today's date beautifully",
            "Write your name in fancy letters", "Draw your breakfast", "Draw something without lifting the pen", "Draw a tiny comic", "Draw your hand",
            "Write a two-line poem", "Write down a question to ask someone", "Write a note and hide it for someone", "Write a note to leave on the table", "Write down what you did today",
            "Write down five words you like", "Write down a recipe you know by heart", "Write down a good memory from school", "Write a list of songs you love", "Write a list of people you like",
            "Write down what you'd do with a free day", "Write down one plan for the weekend", "Write down one thing you learned", "Make a paper airplane", "Make a bookmark",
            "Fold a napkin into something", "Play tic-tac-toe on paper", "Make a small calendar for this week", "Cross one thing off a list", "Read the first page of a new book",
            "Open a book on any page", "Read a recipe you've never tried", "Look at a photo album", "Look up a word in a dictionary", "Address an envelope to someone",
            // For your head and hands
            "Try to remember a dream", "Learn a line by heart", "Count backward from 50", "Think of a word for every letter", "Remember your first home",
            "Plan something to look forward to", "Think of a good question", "Make up a short story", "Practice something you're learning", "Play an instrument, or tap a rhythm",
            "Shuffle a deck of cards", "Balance a pen on your finger", "Try writing with your other hand", "Look through old photos on paper", "Start something you've put off",
            "Count to ten in another language", "Say the alphabet backward", "Name ten animals", "A country for each letter of your name", "Name all your teachers",
            "Multiply two big numbers in your head", "Think of a new use for a spoon", "Invent a sandwich", "Invent a holiday", "Think of three words that rhyme",
            "Remember the best meal you ever had", "Remember your favorite toy", "Retell a movie to yourself", "Picture a place where you felt calm", "Think of a gift for someone",
            "Choose a name for a boat", "Decide one small thing you've put off", "Juggle two soft things", "Build something from what's on the table", "Stack some coins",
            "Tie a knot you know", "Practice your signature", "Snap your fingers with both hands", "Drum on your knees", "Throw paper balls into a basket",
            // With others
            "Say hello to someone nearby", "Ask someone how their day was", "Tell someone a joke", "Give someone a compliment", "Offer someone a drink",
            "Do someone a small favor", "Think of someone you miss", "Plan a surprise for someone", "Remember a kind thing someone did", "Ask someone for a story",
            "Wave to a neighbor", "Ask someone what they're reading", "Ask someone for their favorite song", "Ask someone for advice", "Teach someone a word",
            "Learn a word from someone", "Thank someone for something small", "Tell someone what you like about them", "Hold the door for someone", "Make a drink for two",
            "Invite someone for a walk", "Play a quick game with someone", "Sit with someone for a while", "Remember someone's birthday", "Think of a teacher you'd like to thank",
        )
    }
}
