package io.github.christiantwu.aevum.data

/**
 * The categories Aevum starts the "Categories" arrangement with, in the order they rank when two
 * are the same size. Modelled on an App Library: broad enough that most apps have a home, so
 * "Other" stays short.
 */
enum class AppKind(val label: String) {
    Social("Social"),
    Productivity("Productivity"),
    Finance("Finance"),
    Ai("AI"),
    Utilities("Utilities"),
    Photo("Photo & video"),
    Entertainment("Entertainment"),
    Music("Music & audio"),
    Reading("News & reading"),
    Shopping("Shopping & food"),
    Travel("Travel"),
    Health("Health & fitness"),
    Home("Home & devices"),
    Education("Education"),
    Games("Games"),
}

/** What Aevum can tell about an app on the phone itself, without asking any server. */
data class AppFacts(
    val packageName: String,
    val label: String,
    /** The category the app declares in its own manifest (`android:appCategory`), or -1. */
    val declared: Int = -1,
    /** What the app handles: texting, email, maps, the camera and so on (see [AppRole]). */
    val roles: Set<AppRole> = emptySet(),
    /** Part of the system image (Settings, the stock camera and so on). */
    val system: Boolean = false,
)

/** Jobs an app can be found doing by asking Android which apps handle what. */
enum class AppRole(val kind: AppKind) {
    Texting(AppKind.Social),
    Dialer(AppKind.Social),
    Contacts(AppKind.Social),
    Email(AppKind.Productivity),
    Calendar(AppKind.Productivity),
    Maps(AppKind.Travel),
    Camera(AppKind.Photo),
    Gallery(AppKind.Photo),
    Music(AppKind.Music),
    Fitness(AppKind.Health),
    Weather(AppKind.Reading),
    Browser(AppKind.Utilities),
    Files(AppKind.Utilities),
    Calculator(AppKind.Utilities),
    Clock(AppKind.Utilities),
    AppStore(AppKind.Utilities),
    Vpn(AppKind.Utilities),
    Passwords(AppKind.Utilities),
    Keyboard(AppKind.Utilities),
}

/**
 * Sorts an app into an [AppKind] from what is on the phone: a list of well-known apps, the
 * category an app declares for itself, what it handles, and the words in its name. Plain Kotlin,
 * so it has its own tests. Nothing here leaves the phone, and a wrong guess is one long-press to
 * fix.
 */
object AppClassifier {
    fun classify(app: AppFacts): AppKind? =
        if (app.packageName in UNSORTED) null else known(app.packageName)
            ?: declaredKind(app.declared)
            ?: app.roles.minByOrNull { it.ordinal }?.kind
            ?: byWords(app.packageName, app.label)
            ?: if (app.system) AppKind.Utilities else null

    /** What Android's own `ApplicationInfo.CATEGORY_*` values become. */
    fun declaredKind(category: Int): AppKind? = when (category) {
        0 -> AppKind.Games
        1 -> AppKind.Music
        2 -> AppKind.Entertainment
        3 -> AppKind.Photo
        4 -> AppKind.Social
        5 -> AppKind.Reading
        6 -> AppKind.Travel
        7 -> AppKind.Productivity
        8 -> AppKind.Utilities
        else -> null
    }

    /** A well-known app by its package, exactly or by a "prefix.*" entry. */
    fun known(packageName: String): AppKind? {
        KNOWN[packageName]?.let { return it }
        var dot = packageName.lastIndexOf('.')
        while (dot > 0) {
            PREFIXES[packageName.substring(0, dot)]?.let { return it }
            dot = packageName.lastIndexOf('.', dot - 1)
        }
        return null
    }

    /** The words of a package name and a label: "com.myBank.MobileBanking" gives my, bank, mobile, banking. */
    fun words(packageName: String, label: String): List<String> =
        (packageName.split('.', '_', '-') + label.split(' ', '-', '_', '&', '+', '/', ':', '.', ','))
            .flatMap { it.split(Regex("(?<=[a-z])(?=[A-Z])")) }
            .map { it.lowercase() }
            .filter { it.isNotEmpty() }

    fun byWords(packageName: String, label: String): AppKind? {
        val words = words(packageName, label)
        val joined = (packageName + " " + label).lowercase()
        for ((kind, rule) in WORD_RULES) {
            if (words.any { it in rule.words }) return kind
            if (rule.stems.any { it in joined }) return kind
        }
        return null
    }

    private class Rule(val words: Set<String>, val stems: List<String> = emptyList())

    private fun rule(words: String, stems: String = "") =
        Rule(words.split(' ').filter { it.isNotBlank() }.toSet(), stems.split(' ').filter { it.isNotBlank() })

    // Most specific first: "AI chat" is AI, not Social; a bank's "pay" is Finance, not Shopping.
    private val WORD_RULES: List<Pair<AppKind, Rule>> = listOf(
        AppKind.Ai to rule("ai gpt chatgpt llm copilot gemini claude perplexity grok deepseek kimi bard chatbot", "chatbot"),
        AppKind.Games to rule("game games gaming puzzle puzzles chess solitaire sudoku crossword arcade casino slots poker rpg mahjong", "games"),
        AppKind.Finance to rule(
            "bank banking pay paypal payments wallet money cash finance financial invest investing investment stocks stock trade trading " +
                "broker brokerage crypto bitcoin btc eth coin coins credit loan loans mortgage insurance insure tax taxes budget venmo zelle rewards",
            "bank wallet finance invest crypto insur mortgage",
        ),
        AppKind.Travel to rule(
            "travel trip trips flight flights airline airlines airways hotel hotels booking maps map navigation transit metro rail train " +
                "trains bus taxi cab ride rides rideshare parking charging charger rental rentals tours vacation cruise airport",
            "airline airways travel hotel",
        ),
        AppKind.Health to rule(
            "health fit fitness workout workouts gym yoga run running cycling steps sleep meditation mindful mindfulness calm diet nutrition " +
                "calorie calories medical doctor pharmacy clinic hospital hiking golf tennis",
            "fitness health workout",
        ),
        AppKind.Music to rule("music radio podcast podcasts audio audiobook audiobooks songs lyrics karaoke", "music podcast"),
        AppKind.Entertainment to rule("tv movies movie cinema film films stream streaming anime drama dramas series tickets ticket theater theatre"),
        AppKind.Shopping to rule(
            "shop shopping deals coupon coupons food eats delivery grocery groceries restaurant restaurants pizza coffee recipe recipes cooking",
            "shopping grocery",
        ),
        AppKind.Reading to rule("news weather radar reader reading book books kindle magazine magazines rss feed feeds bible wiki wikipedia", "news weather"),
        AppKind.Photo to rule("camera cam photo photos gallery picture pictures image images selfie collage", "photo camera"),
        AppKind.Education to rule("learn learning language languages school study course courses dictionary tutor class classroom", "learn"),
        AppKind.Productivity to rule(
            "mail email calendar notes note docs document documents office pdf scan scanner todo tasks task planner meeting meetings " +
                "drive cloud markdown sheets spreadsheet crm invoice",
            "mail notes pdf",
        ),
        AppKind.Home to rule("home smarthome nest thermostat doorbell wear watch companion car cars tesla vehicle buds earbuds speaker router mesh", "smarthome"),
        AppKind.Social to rule("chat messenger message messages messaging social sms mms call calls voip dating community forum"),
        AppKind.Utilities to rule(
            "vpn browser launcher keyboard files file clock alarm calculator calc compass flashlight torch qr barcode speedtest remote " +
                "desktop terminal shell backup sync password passwords pass authenticator auth otp wallpaper wallpapers icon icons " +
                "widget widgets theme themes cleaner battery settings tools toolbox translate translator recorder carrier esim telecom",
            "vpn launcher keyboard authenticator",
        ),
    )

    private fun table(vararg entries: Pair<AppKind, String>): Pair<Map<String, AppKind>, Map<String, AppKind>> {
        val exact = HashMap<String, AppKind>()
        val prefixes = HashMap<String, AppKind>()
        entries.forEach { (kind, list) ->
            list.split(Regex("\\s+")).filter { it.isNotBlank() }.forEach { p ->
                if (p.endsWith(".*")) prefixes[p.removeSuffix(".*")] = kind else exact[p] = kind
            }
        }
        return exact to prefixes
    }

    // Widely used apps whose names give nothing away. Not a list of anyone's phone: popular apps
    // in each category, and their makers' prefixes where every app they make is one kind.
    private val TABLES = table(
        AppKind.Social to """
            com.whatsapp com.whatsapp.w4b org.telegram.messenger org.telegram.plus com.facebook.katana com.facebook.orca
            com.facebook.lite com.facebook.mlite com.instagram.android com.instagram.barcelona com.twitter.android
            com.snapchat.android com.discord com.reddit.frontpage com.linkedin.android com.pinterest com.tumblr
            jp.naver.line.android com.viber.voip com.kakao.talk com.skype.raider im.vector.app org.joinmastodon.android
            xyz.blueskyweb.app com.bereal.ft com.google.android.apps.messaging com.google.android.dialer
            com.google.android.contacts com.google.android.apps.googlevoice com.android.messaging com.android.dialer
            com.android.contacts com.samsung.android.messaging com.tinder com.bumble.app co.hinge.app
            com.zhiliaoapp.musically com.ss.android.ugc.aweme com.ss.android.ugc.trill chat.simplex.app im.molly.app
            com.wire org.briarproject.briar.android com.google.android.apps.tachyon com.textra com.groupme.android
            com.quora.android
        """,
        AppKind.Productivity to """
            com.google.android.gm com.google.android.calendar com.google.android.keep com.google.android.apps.docs
            com.google.android.apps.docs.editors.docs com.google.android.apps.docs.editors.sheets
            com.google.android.apps.docs.editors.slides com.google.android.apps.tasks com.google.android.apps.meetings
            com.microsoft.office.outlook com.microsoft.office.word com.microsoft.office.excel
            com.microsoft.office.powerpoint com.microsoft.office.onenote com.microsoft.office.officehubrow
            com.microsoft.teams com.microsoft.todos com.microsoft.skydrive com.Slack us.zoom.videomeetings com.notion.id
            com.todoist com.evernote com.dropbox.android com.box.android com.adobe.reader com.adobe.scan.android
            com.asana.app com.ticktick.task com.monday.monday me.proton.android.drive me.proton.android.calendar
            app.grapheneos.pdfviewer com.airtable.android com.zoho.mail com.readdle.spark org.fossify.notes
            org.fossify.calendar com.google.android.apps.recorder
        """,
        AppKind.Finance to """
            com.paypal.android.p2pmobile com.bankofamerica.cashpromobile com.capitalone.mobile com.discoverfinancial.mobile
            com.usaa.mobile.android.usaa com.coinbase.android com.fidelity.android com.schwab.mobile com.vanguard com.mint
            com.youneedabudget.evergreen.app com.google.android.apps.walletnfcrel com.revolut.revolut
            com.transferwise.android com.zellepay.zelle com.sofi.mobile com.ally.MobileBanking com.etrade.mobilepro.activity
            com.binance.dev com.kraken.trade com.krakenfutures de.number26.android com.klarna.android com.monzo.android
            com.starlingbank.android com.chime.chime
        """,
        AppKind.Ai to """
            com.openai.chatgpt com.google.android.apps.bard com.microsoft.copilot com.mistral.chat com.character.ai
            ai.character.app com.quora.poe com.meta.ai
        """,
        AppKind.Utilities to """
            com.android.settings com.google.android.deskclock com.android.deskclock com.google.android.calculator
            com.android.calculator2 com.android.vending com.google.android.apps.authenticator2 com.authy.authy
            com.lastpass.lpandroid com.agilebits.onepassword com.onepassword.android com.google.android.apps.nbu.files
            com.android.documentsui com.google.android.documentsui app.grapheneos.apps app.grapheneos.info
            app.attestation.auditor dev.imranr.obtainium com.nordvpn.android com.wireguard.android net.mullvad.mullvadvpn
            org.torproject.torbrowser com.google.android.apps.translate com.google.android.googlequicksearchbox
            com.android.chrome org.mozilla.firefox org.mozilla.fenix org.mozilla.focus com.brave.browser
            com.duckduckgo.mobile.android com.microsoft.emmx app.vanadium.browser com.opera.browser
            com.google.chromeremotedesktop com.google.android.apps.credentialmanager app.lawnchair
            com.google.android.inputmethod.latin com.google.android.apps.tips com.google.android.apps.subscriptions.red
            com.verizon.* com.vzw.* com.tmobile.* com.att.* com.fedex.* com.ups.* com.usps.* com.google.android.apps.adm
        """,
        AppKind.Photo to """
            com.google.android.apps.photos com.google.android.GoogleCamera app.grapheneos.camera com.android.camera2
            com.adobe.lrmobile com.adobe.psmobile com.vsco.cam com.lemon.lvoverseas com.picsart.studio com.canva.editor
            com.snapseed com.niksoftware.snapseed com.google.android.apps.photos.scanner org.fossify.gallery
            com.simplemobiletools.gallery.pro com.google.android.apps.pixel.creativeassistant
        """,
        AppKind.Entertainment to """
            com.google.android.youtube com.google.android.apps.youtube.unplugged com.google.android.videos
            com.netflix.mediaclient com.disney.disneyplus com.hulu.plus com.amazon.avod.thirdpartyclient com.wbd.stream
            com.hbo.hbonow tv.twitch.android.app com.plexapp.android org.videolan.vlc com.peacocktv.peacockandroid
            com.crunchyroll.crunchyroid com.paramount.android.pplus com.apple.atve.androidtv.appletv
            com.google.android.apps.youtube.kids com.tubitv com.pluto.tv com.roku.remote
        """,
        AppKind.Music to """
            com.spotify.music com.google.android.apps.youtube.music com.apple.android.music deezer.android.app
            com.soundcloud.android com.pandora.android com.amazon.mp3 au.com.shiftyjelly.pocketcasts
            com.bambuna.podcastaddict com.shazam.android com.aspiro.tidal com.google.android.apps.podcasts
            com.maxmpz.audioplayer
        """,
        AppKind.Reading to """
            com.google.android.apps.magazines flipboard.app com.nytimes.android com.cnn.mobile.android.phone
            bbc.mobile.news.ww com.washingtonpost.rainbow com.bloomberg.android.plus com.guardian
            com.google.android.apps.books com.feedly com.ideashower.readitlater.pro com.instapaper.android org.wikipedia
            com.weather.Weather com.accuweather.android com.google.android.apps.weather org.breezyweather
            com.audiobooks.androidapp com.goodreads com.apnews.android com.reuters.news
        """,
        AppKind.Shopping to """
            com.amazon.mShop.android.shopping com.alibaba.aliexpresshd com.einnovation.temu com.zzkko com.target.ui
            com.walmart.android com.ikea.kompis com.wayfair.wayfair com.offerup com.poshmark.app com.mercari com.depop
            com.jingdong.app.mall com.xunmeng.pinduoduo com.ubercab.eats com.grubhub.android com.instacart.client
            com.mcdonalds.app com.starbucks.mobilecard com.cvs.launchers.cvs
        """,
        AppKind.Travel to """
            com.google.android.apps.maps com.waze com.ubercab com.booking com.tripadvisor.tripadvisor com.kayak.android
            com.hopper.mountainview.play com.jetblue.JetBlueAndroid com.citymapper.app.release com.thetransitapp.droid
            net.osmand net.osmand.plus com.mapswithme.maps.pro com.ihg.apps.android com.tripit

        """,
        AppKind.Health to """
            com.google.android.apps.fitness com.myfitnesspal.android com.nike.plusgps com.nike.ntc com.calm.android
            com.getsomeheadspace.android com.ouraring.oura com.whoop.android com.google.android.apps.healthdata
            com.onepeloton.callisto

        """,
        AppKind.Home to """
            com.google.android.apps.chromecast.app com.google.android.apps.wear.companion
            com.google.android.apps.wearables.maestro.companion com.samsung.android.app.watchmanager
            com.philips.lighting.hue2 com.ring.android com.arlo.app com.ecobee.athenamobile com.amazon.dee.app
        """,
        AppKind.Education to """
            com.duolingo com.google.android.apps.labs.language.tailwind org.khanacademy.android com.quizlet.quizletandroid
            com.babbel.mobile.android.en com.memrise.android.memrisecompanion
        """,
        AppKind.Games to """
            com.supercell.* com.king.* com.rovio.* com.mojang.* com.roblox.client com.miHoYo.* com.HoYoverse.* com.ea.*
            com.gameloft.* com.zynga.* com.playrix.* com.innersloth.spacemafia com.nianticlabs.* com.chess
            org.lichess.mobileapp com.tencent.ig com.activision.* com.nintendo.* com.netflix.NGP.*
        """,
    )

    /**
     * Well-known apps that fit none of the kinds, and would be misfiled by what they handle (an
     * estate agent's app opens maps, but it is not travel).
     */
    private val UNSORTED = setOf(
        "com.redfin.android", "com.trulia.android",
    )

    private val KNOWN: Map<String, AppKind> = TABLES.first
    private val PREFIXES: Map<String, AppKind> = TABLES.second
}
