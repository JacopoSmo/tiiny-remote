package app.tiinyremote

/**
 * The Translate test's source texts (5.8.96): fixed, written for the app, one to three sentences each, so the
 * grader's job stays small and a model that goes wrong does so where the key can catch it. Four levels per language,
 * rising in what they demand:
 *
 * 1. Plain: vocabulary and grammar, nothing hidden. The key: every fact is there.
 * 2. Everyday message: tone and register, the way people really write. The key: natural, not word for word.
 * 3. Idioms and figures: meaning over words. The key: carried by meaning, unless the target has a matching idiom.
 * 4. The hard case of that language: what that language makes difficult (German compounds, English phrasal verbs
 *    and understatement, French false friends, Japanese subjects left unsaid, Chinese four-character sayings…).
 *
 * 5. Literary prose (5.8.97), where a passage could be checked: two or three sentences by an author long out of
 *    copyright, taken letter for letter from the Project Gutenberg e-book named with it (old spelling included),
 *    never written from memory. It tests whether the voice arrives: register, the sentence's arc, the images. Its
 *    marks have a column of their own and stay out of the mark that decides "Translates": a model judges "is the
 *    meaning right" far more reliably than "does it sound like 1840". Every language has a passage since 5.8.110.
 *
 * [Text.reviewed] false: an idiom or hard-case text in a language where the app's author couldn't have it confirmed
 * by a speaker or a second source, or a prose passage typed from a page that no text could be compared with; shown as "unreviewed" beside its marks.
 */
object TranslateTexts {
    class Text(val text: String, val key: String, val reviewed: Boolean = true, /** Where a prose passage is from. */ val source: String = "")

    val LEVELS = listOf("Plain", "Everyday", "Idioms", "Hard case", "Prose")

    /** The first this many levels make the mark that decides "Translates"; the prose level stays out of it. */
    const val MARKED = 4

    /** Raised when a text or key changes (2: 5.8.97): marks of other texts don't compare, so the statistics start afresh. */
    const val VERSION = 2

    /** What each level tests, for the ⓘ page. */
    val LEVEL_NOTES = listOf(
        "Plain: vocabulary and grammar, nothing hidden. Every fact must be there: place, time, platform.",
        "Everyday message: tone and register, the way people really write. Natural wording, not word for word.",
        "Idioms and figures: meaning over words. An idiom is carried by its meaning, unless the target language has a matching one.",
        "The hard case of that language: what it makes difficult, such as German compounds, English understatement or a Japanese subject left unsaid.",
        "Literary prose: whether the voice arrives. A passage by an author long out of copyright, from the edition named with it. Its own column; it stays out of the mark.",
    )

    private const val EVERYDAY = "A polite, informal request among friends: to be told by Friday whether it suits the other person. Natural wording, not word for word."
    private fun prose(author: String, year: String) = "Literary prose ($author, $year): the elevated, older register kept, not modern chat. " +
        "Each sentence kept as one thought, not cut up or summarised. Every image and detail kept."
    private fun plain(city: String) = "Every fact is there: a train, to $city, at 8.15, from platform (or track) 3."

    /** The prose passages, letter for letter from the editions named (the first eleven fetched 22 Dec 2026). */
    val PROSE: Map<String, Text> = mapOf(
        "Chinese" to Text("這和尚因在山中拾柴，看見人家放的許多牛，內中有一條牛見這和尚，把兩眼睜睜的只望著他。和尚覺得心動，走到那牛跟前，那牛就兩眼拋梭的淌下淚來。和尚慌到牛眼前跪下，牛伸出舌頭來舐他的頭，舐著，那眼淚越發多了。", prose("Wu Jingzi", "about 1750"), source = "Wu Jingzi, Rulin waishi (The Scholars) (about 1750); Project Gutenberg e-book 24032"),
        "Dutch" to Text("Ik, lezer, heb u in myn verhaal dikwyls op den grooten weg gelaten, schoon 't my moeite kostte u niet meetevoeren in 't kreupelhout. Ik vreesde dat de wandeling u verdrieten zou, daar ik niet wist of ge vermaak zoudt scheppen in de bloemen of planten die ik u wyzen wilde.", prose("Multatuli", "1860"), source = "Multatuli, Max Havelaar (1860); Project Gutenberg e-book 11024"),
        "English" to Text("Then she went towards him, and might have represented a heaven-sent angel coming with a promise that the short hours remaining should yet be filled with that faithful love which clings the closer to a comprehended grief. His glance in reply to hers was so chill that she felt her timidity increased; yet she turned and passed her hand through his arm.", prose("George Eliot", "1871–72"), source = "George Eliot, Middlemarch (1871–72); Project Gutenberg e-book 145"),
        "French" to Text("Longtemps on avait cru qu’elle finirait par embrasser la vie religieuse. A vingt ans on lui voyait de la répugnance à aller au bal, et si elle y suivait son père, ce n’était que par obéissance et pour ne pas nuire aux intérêts de son ambition.", prose("Stendhal", "1839"), source = "Stendhal, La Chartreuse de Parme (1839); Project Gutenberg e-book 796"),
        "German" to Text("Anderer Orten muß man das Bedeutende aufsuchen, hier werden wir davon überdrängt und überfüllt. Wie man geht und steht, zeigt sich ein landschaftliches Bild aller Art und Weise, Paläste und Ruinen, Gärten und Wildnis, Fernen und Engen, Häuschen, Ställe, Triumphbögen und Säulen, oft alles zusammen so nah, daß es auf ein Blatt gebracht werden könnte.", prose("Goethe", "1816–17"), source = "Goethe, Italienische Reise (1816–17); Project Gutenberg e-book 2404"),
        "Greek" to Text("Άπαξ μόνον ήνοιξε τους οφθαλμούς, το δε βλέμμα του εμαρτύρει ότι μας ανεγνώριζεν, αλλά δεν ηδυνήθη να προφέρη λέξιν και έκλεισε πάλιν τα βλέφαρα. Η αναπνοή του εξήρχετο δυσκολωτέρα του στήθους, και εφαίνετο ότι τον βασανίζει η δύσπνοια.", prose("Demetrios Vikelas", "1879"), source = "Demetrios Vikelas, Loukis Laras (1879); Project Gutenberg e-book 29062"),
        "Italian" to Text("Gli pareva mill'anni d'esser fuori e lontano da quell'osteria, da quel paese; e più di dieci volte aveva detto a sè stesso; andiamo, andiamo. Ma quella paura di dar sospetto, cresciuta allora oltremodo, e fatta tiranna di tutti i suoi pensieri, l'aveva tenuto sempre inchiodato sulla panca.", prose("Alessandro Manzoni", "1840"), source = "Alessandro Manzoni, I promessi sposi (1840); Project Gutenberg e-book 45334"),
        "Japanese" to Text("下人は、頸をちぢめながら、山吹の汗衫に重ねた、紺の襖の肩を高くして門のまわりを見まわした。雨風の患のない、人目にかかる惧のない、一晩楽にねられそうな所があれば、そこでともかくも、夜を明かそうと思ったからである。", prose("Akutagawa Ryunosuke", "1915"), source = "Akutagawa Ryunosuke, Rashomon (1915); Project Gutenberg e-book 1982"),
        "Portuguese" to Text("Carlos esperou, passeando lentamente no patamar. Do segundo andar vinha um barulho alegre de crianças brincando; por cima, o moço do Cruges esfregava a escada com estrondo, assobiando desesperadamente o fado. Um longo minuto arrastou-se, depois outro, infindavel.", prose("Eça de Queirós", "1888"), source = "Eça de Queirós, Os Maias (1888); Project Gutenberg e-book 40409"),
        "Spanish" to Text("Se diría que ella ignora el poder de sus ojos y no sabe que sirven más que para ver. Cuando fija en alguien la vista, es tan clara, franca y pura la dulce luz de su mirada, que, en vez de hacer nacer ninguna mala idea, parece que crea pensamientos limpios; que deja en reposo grato a las almas inocentes y castas, y mata y destruye todo incentivo en las almas que no lo son.", prose("Juan Valera", "1874"), source = "Juan Valera, Pepita Jiménez (1874); Project Gutenberg e-book 17223"),
        "Swedish" to Text("Han förstod alltsammans, men han kunde icke få fram ett ord, och han stod så under flickans förtrollning att han icke en gång kunde leta fram några ovänliga känslor mot henne. Han visste visserligen, att en kniv gått igenom hans hjärta, men smärtan hade ännu icke haft tid att infinna sig.", prose("August Strindberg", "1879"), source = "August Strindberg, Röda rummet (1879); Project Gutenberg e-book 57052"),
        // 5.8.110: eight more, from the editions the app's author was sent on 25 Dec 2026. Three couldn't be checked
        // by machine against a text (typed from a scan or page image, or an edition not named): unreviewed.
        "Arabic" to Text("واما حديث القلب فهو ذلك المنثور او المنظوم الذي تسمعه فتشعر ان صاحبه قد جلس الى جانبك ليتحدث اليك كما يتحدث الجليس الى جليسه، او ليصور لك ما لا تعرف من مشاهد الكون، او سرائر القلوب، او ليفضي اليك بغرض من اغراض نفسه، او لينفس عنك كربة من كرب نفسك …", prose("Mustafa Lutfi al-Manfaluti", "about 1910"), reviewed = false, source = "Mustafa Lutfi al-Manfaluti, al-Nazarat (about 1910), introduction; complete works, Dar al-Jil, Beirut 1984, p. 43 (typed from the scan, spelling as printed; cut at the end)"),
        "Czech" to Text("Pan Rybka se najednou zastavil: právě když chtěl přejít přes běloučkou ulici k svým vrátkům, viděl, že i ty šlépěje, které tu byly před ním, odbočují z chodníku a míří přes ulici k jeho vrátkům. Kdo by to ke mně šel? řekl si zaraženě a sledoval očima ty jasné šlépěje. Bylo jich pět; a přesně uprostřed ulice se končily ostrým otiskem levé nohy; dál už nebylo nic, jen neporušený a nedotčený sníh.", prose("Karel Čapek", "1929"), source = "Karel Čapek, Povídky z jedné kapsy (1929), \"Šlépěje\"; e-book of the Municipal Library of Prague"),
        "Hindi" to Text("मजबूरी में हमें उन लोगों की याद आती है, जिनकी सूरत भी विस्मृत हो चुकी होती है। विदेश में हमें अपने मुहल्ले का नाई या कहार भी मिल जाए तो हम उसके गले मिल जाते हैं, चाहे देश में उससे कभी सीधे मुँह बात भी न की हो।", prose("Premchand", "1925"), reviewed = false, source = "Premchand, Rangbhoomi (1925); e-book, edition not named (typed from the page)"),
        "Korean" to Text("거지반 집에 다 내려와서 나는 호드기 소리를 듣고 발이 딱 멈추었다. 산기슭에 널려 있는 굵은 바윗돌 틈에 노란 동백꽃이 소보록하니 깔리었다. 그 틈에 끼어 앉아서 점순이가 청승맞게시리 호드기를 불고 있는 것이다.", prose("Kim Yu-jeong", "1936"), source = "Kim Yu-jeong, Dongbaek-kkot (1936); online edition at hanabira.org"),
        "Polish" to Text("Przestała bywać u sąsiadów, bo byli dawno znani i niezabawni; nie wychodziła na przechadzki, bo nic ciekawego ani miłego nie znajdowała w widoku nieba, ziemi i wszystkiego, co było na nich. Ogarniało ją coś bardzo podobnego do lenistwa ciała i duszy. Samo przejście z domu do ogrodowej altany nużyło ją niekiedy.", prose("Eliza Orzeszkowa", "1888"), source = "Eliza Orzeszkowa, Nad Niemnem (1888); e-book of Wolne Lektury"),
        "Russian" to Text("У него за плечом слева тихо шагает его главный кучер Комарь, баринов друг и наперсник, давно уже утративший свое крестное имя и от всех называемый Комарем. У Комаря вовсе не было с собой ни пытальных орудий, ни двух мертвых голов, ни мешка из испачканной кровью холстины, а он просто нес под мышкой скамейку, старенький пунцовый коверчик да пару бычьих туго надутых пузырей, связанных один с другим суконною покромкой.", prose("Nikolai Leskov", "1872"), source = "Nikolai Leskov, Soboryane (1872), part 1; compared with the edition of 100bestbooks.ru, which writes ё in four of its words"),
        "Turkish" to Text("Gümüş gibi parlayan bu güzel kaşağının dişlerine baktım. Çok keskin, çok sivriydi. Biraz körletmek için duvarın taşlarına sürtmeye başladım. Dişleri bozulunca tekrar denedim. Yine atların hiçbiri durmuyordu. Kızdım. Öfkemi sanki kaşağıdan çıkarmak istedim.", prose("Ömer Seyfettin", "1919"), reviewed = false, source = "Ömer Seyfettin, Kaşağı (1919); e-book, edition not named (today's spelling; may be lightly modernised)"),
        "Ukrainian" to Text("За Россю під високою скелею блищав на сонці новий гарний панський млин, увесь обтесаний, обмальований, як цяцька, з покрівлею з дощок, з двома вікнами, з білими стовпами, навіть з ґанком. Четверо коліс неначе залюбки та заіграшки крутились на ясному сонці й сипали бризками на всі боки.", prose("Ivan Nechuy-Levytsky", "1878"), source = "Ivan Nechuy-Levytsky, Kaidasheva simia (1878); e-book after the Naukova Dumka edition of 1965"),
    )

    private val BASE: Map<String, List<Text>> = mapOf(
        "Arabic" to listOf(
            Text("يغادر القطار المتجه إلى الإسكندرية الساعة 8.15 من الرصيف رقم 3.", plain("Alexandria")),
            Text("هل يمكنك أن تخبرني قبل يوم الجمعة إن كان ذلك يناسبك؟", EVERYDAY),
            Text("لقد أصبتَ كبد الحقيقة، لكن سبق السيف العذل.", "Two idioms by meaning: \"you have hit on the exact truth\" and \"it is too late now\"; no liver, sword or blame taken literally.", reviewed = false),
            Text("سافرت الأختان أمس، وستعودان بعد غدٍ إن شاء الله.", "The dual: the two sisters. They travelled yesterday and return the day after tomorrow; \"in shā' Allāh\" kept as \"God willing\" or \"hopefully\".", reviewed = false),
        ),
        "Chinese" to listOf(
            Text("开往上海的火车8点15分从3号站台发车。", plain("Shanghai")),
            Text("你能在周五之前告诉我一下你方不方便吗？", EVERYDAY),
            Text("你真是一针见血，可惜现在已经是马后炮了。", "Two idioms by meaning: \"you put your finger exactly on it\" and \"it comes too late, after the event\"; no needle, blood, horse or cannon taken literally."),
            Text("他总是画蛇添足，结果弄巧成拙。", "Two four-character sayings by meaning: he always spoils things by adding what isn't needed, and his cleverness backfires; no snake with feet taken literally."),
        ),
        "Czech" to listOf(
            Text("Vlak do Brna odjíždí v 8.15 z třetího nástupiště.", plain("Brno")),
            Text("Mohl bys mi dát do pátku vědět, jestli se ti to hodí?", EVERYDAY),
            Text("Uhodil jsi hřebíček na hlavičku, ale teď už je to s křížkem po funuse.", "Two idioms by meaning: \"you got it exactly right\" and \"it is too late now\"; no cross after a funeral taken literally."),
            Text("Prý tu knížku četl celý týden, ale nedočetl ji.", "\"Prý\": reportedly, or he says so. The verb aspect: he was reading the book all week but did not finish it. A book (the diminutive may show as \"little book\" or not)."),
        ),
        "Dutch" to listOf(
            Text("De trein naar Utrecht vertrekt om 8.15 uur van spoor 3.", plain("Utrecht")),
            Text("Zou je me voor vrijdag even kunnen laten weten of het je uitkomt?", EVERYDAY),
            Text("Je slaat de spijker op zijn kop, maar nu is het mosterd na de maaltijd.", "Two idioms by meaning: \"you got it exactly right\" and \"it comes too late to be of use\"; no mustard after the meal taken literally."),
            Text("Kom gerust even langs, het is hier hartstikke gezellig, maar doe maar gewoon.", "The small words carry it: \"feel free to drop by\", \"it's really cosy (pleasant, convivial) here\", \"just be yourself, no fuss\". Not word for word."),
        ),
        "English" to listOf(
            Text("The train to Bristol leaves at 8.15 from platform 3.", plain("Bristol")),
            // "Hey Tom" (5.8.97): English "you" doesn't show that this is among friends, and a formal translation was marked down for it.
            Text("Hey Tom, could you let me know by Friday whether that works for you?", EVERYDAY),
            Text("You've hit the nail on the head, but that ship has sailed.", "Two idioms by meaning: \"you got it exactly right\" and \"it is too late now\"; no nail or ship taken literally, unless the target language says it that way."),
            Text("It took me a while to get over it, but the result was not bad at all.", "The phrasal verb \"get over\": to recover from it. The understatement \"not bad at all\": quite good, more than merely acceptable."),
        ),
        "French" to listOf(
            Text("Le train pour Lyon part à 8 h 15 de la voie 3.", plain("Lyon")),
            Text("Tu pourrais me dire d'ici vendredi si ça te va ?", EVERYDAY),
            Text("Tu as mis le doigt dessus, mais maintenant les carottes sont cuites.", "Two idioms by meaning: \"you put your finger exactly on it\" and \"it is all over, too late now\"; no cooked carrots taken literally."),
            Text("Vous pouvez me tutoyer. Actuellement, je travaille dans une librairie et j'assiste à beaucoup de conférences.", "\"Tutoyer\": to use the informal \"you\" (first-name terms). The false friends: \"actuellement\" is currently, \"librairie\" a bookshop, \"assister à\" to attend, \"conférences\" lectures or talks."),
        ),
        "German" to listOf(
            Text("Der Zug nach Bern fährt um 8.15 Uhr auf Gleis 3.", plain("Bern")),
            // "Du", "Dir" (5.8.97, the user's idea): the courtesy capitals of a letter, and still the informal you.
            Text("Könntest Du mir bis Freitag kurz Bescheid geben, ob es bei Dir klappt?", EVERYDAY + " The capital Du and Dir are a letter's courtesy: still the informal you, never the formal one."),
            Text("Da hast du den Nagel auf den Kopf getroffen, aber jetzt ist der Zug abgefahren.", "Two idioms by meaning: \"you got it exactly right\" and \"it is too late now\"; no nail or departed train taken literally, unless the target language says it that way."),
            Text("Die Rechtsschutzversicherungsgesellschaft verlangt eine Arbeitsunfähigkeitsbescheinigung.", "Each compound unpacked correctly: a legal expenses insurance company; a certificate of incapacity for work (a sick note). The company demands it."),
        ),
        "Greek" to listOf(
            Text("Το τρένο για τη Θεσσαλονίκη φεύγει στις 8.15 από την αποβάθρα 3.", plain("Thessaloniki")),
            Text("Θα μπορούσες να μου πεις μέχρι την Παρασκευή αν σε βολεύει;", EVERYDAY),
            Text("Έπεσες διάνα, αλλά τώρα πια το πουλάκι πέταξε.", "Two idioms by meaning: \"you got it exactly right\" and \"the chance is gone, it is too late\"; no bird that flew taken literally.", reviewed = false),
            Text("Έλα να πιούμε ένα καφεδάκι· θα σου πω τα νέα με την ησυχία μας.", "\"Come, let's have a coffee\" (the diminutive: a nice little coffee); \"I'll tell you the news at our leisure, unhurried\".", reviewed = false),
        ),
        "Hindi" to listOf(
            Text("दिल्ली जाने वाली ट्रेन 8.15 बजे प्लेटफ़ॉर्म 3 से छूटती है।", plain("Delhi")),
            Text("क्या तुम शुक्रवार तक मुझे बता सकते हो कि तुम्हारे लिए यह ठीक रहेगा या नहीं?", EVERYDAY),
            Text("तुमने बिल्कुल सही नब्ज़ पकड़ी है, पर अब पछताए होत क्या जब चिड़िया चुग गई खेत।", "Two figures by meaning: \"you have put your finger exactly on it\" and \"it is no use regretting now, it is too late\"; no pulse, birds or field taken literally.", reviewed = false),
            Text("पिताजी कल आएँगे; आप उनसे मिल लीजिएगा।", "\"कल\" with the future: tomorrow, not yesterday. Father (respectful) comes tomorrow; a polite request to meet him. The plural of respect is \"him\", not \"them\".", reviewed = false),
        ),
        "Italian" to listOf(
            Text("Il treno per Bologna parte alle 8.15 dal binario 3.", plain("Bologna")),
            Text("Mi potresti far sapere entro venerdì se per te va bene?", EVERYDAY),
            Text("Hai colto nel segno, ma ormai è acqua passata.", "Two idioms by meaning: \"you got it exactly right\" and \"it is in the past now, it no longer matters\"; no water taken literally, unless the target language says it that way."),
            Text("Credevo che fosse già partito; mi ha lasciato solo un bigliettino sul tavolino.", "The subjunctive: I thought he had already left. The diminutives: he left me only a little note on the small table (coffee table)."),
        ),
        "Japanese" to listOf(
            Text("京都行きの電車は8時15分に3番線から出ます。", plain("Kyoto")),
            Text("金曜日までに都合がいいかどうか、ちょっと教えてもらえる？", EVERYDAY),
            Text("まさに図星だね。でも、もう後の祭りだよ。", "Two idioms by meaning: \"you got it exactly right\" and \"it is too late now\"; no bull's-eye or festival taken literally, unless the target language says it that way."),
            Text("昨日お電話を差し上げましたが、いらっしゃらなかったので、また改めてご連絡いたします。", "The subjects left unsaid are supplied: I called yesterday, you were not there, so I will contact you again. Formal, polite register."),
        ),
        "Korean" to listOf(
            Text("부산행 기차는 8시 15분에 3번 승강장에서 출발합니다.", plain("Busan")),
            Text("금요일까지 괜찮은지 좀 알려 줄 수 있어?", EVERYDAY),
            Text("정곡을 찔렀네. 하지만 이제 와서는 소 잃고 외양간 고치는 격이야.", "Two idioms by meaning: \"you got it exactly right\" and \"it is too late now\" (mending the barn after the cow is lost); the target's own saying or the plain meaning.", reviewed = false),
            Text("할머니께서 진지를 드시고 계셔서 나중에 다시 전화드리겠습니다.", "Grandmother is having her meal (honorific forms), so I (left unsaid) will call again later. Polite, formal register.", reviewed = false),
        ),
        "Polish" to listOf(
            Text("Pociąg do Krakowa odjeżdża o 8.15 z peronu 3.", plain("Kraków")),
            Text("Mógłbyś dać mi znać do piątku, czy ci pasuje?", EVERYDAY),
            Text("Trafiłeś w sedno, ale teraz to już musztarda po obiedzie.", "Two idioms by meaning: \"you got it exactly right\" and \"it comes too late to be of use\"; no mustard after dinner taken literally."),
            Text("Czytałem tę książkę cały wieczór, ale jej nie przeczytałem; kupiłem ją babci na imieninki.", "The verb aspect: I was reading the book all evening but did not finish it. I bought it for grandma for her name day."),
        ),
        "Portuguese" to listOf(
            Text("O comboio para o Porto parte às 8h15 da linha 3.", plain("Porto")),
            Text("Podias dizer-me até sexta-feira se te dá jeito?", EVERYDAY),
            Text("Acertaste em cheio, mas agora Inês é morta.", "Two idioms by meaning: \"you got it exactly right\" and \"it is too late now\"; no dead Inês taken literally."),
            Text("É melhor irmos já, antes de eles chegarem; estou cheio de saudades da minha terrinha.", "The personal infinitive: we had better go now, before they arrive. \"Saudades\": I miss it badly, I am homesick. \"Terrinha\": my (dear) home town or homeland."),
        ),
        "Russian" to listOf(
            Text("Поезд в Казань отправляется в 8.15 с третьей платформы.", plain("Kazan")),
            Text("Ты не мог бы до пятницы дать мне знать, удобно ли тебе?", EVERYDAY),
            Text("Ты попал в самую точку, но теперь поезд ушёл.", "Two idioms by meaning: \"you got it exactly right\" and \"it is too late now\"; no departed train taken literally, unless the target language says it that way."),
            Text("Он ходил в магазин, но хлеба так и не купил. «Хлеб остался?» — «Да нет, наверное».", "\"Ходил\": he went to the shop and came back. \"Так и не купил\": he never did buy bread. \"Да нет, наверное\": probably not (not \"yes no maybe\")."),
        ),
        "Spanish" to listOf(
            Text("El tren a Sevilla sale a las 8.15 del andén 3.", plain("Seville")),
            Text("¿Me podrías avisar antes del viernes si te viene bien?", EVERYDAY),
            Text("Has dado en el clavo, pero ya es agua pasada.", "Two idioms by meaning: \"you got it exactly right\" and \"it is in the past now, it no longer matters\"; no nail or water taken literally, unless the target language says it that way."),
            // "Luis" (5.8.100): without a name the verb is "I" as well as "he", and "if only I had come" was marked down.
            Text("Ojalá Luis hubiera venido antes; la abuelita le había guardado un cafecito.", "The subjunctive wish: if only Luis had come earlier. The diminutives carry affection: granny had kept a little coffee for him."),
        ),
        "Swedish" to listOf(
            Text("Tåget till Uppsala går klockan 8.15 från spår 3.", plain("Uppsala")),
            Text("Skulle du kunna höra av dig senast på fredag om det passar dig?", EVERYDAY),
            Text("Du slog huvudet på spiken, men nu är det kört.", "Two idioms by meaning: \"you got it exactly right\" and \"it is too late now, it's over\"; no nail taken literally, unless the target language says it that way."),
            Text("Ska vi ta en fika? Det är lagom varmt ute, och jag orkar inte jobba mer.", "\"Fika\": a coffee break together. \"Lagom varmt\": just pleasantly warm. \"Orkar inte\": I haven't the energy to (can't be bothered to) work any more."),
        ),
        "Turkish" to listOf(
            Text("Ankara treni saat 8.15'te 3. perondan kalkıyor.", plain("Ankara")),
            Text("Sana uyup uymadığını cumaya kadar bana haber verebilir misin?", EVERYDAY),
            Text("Tam üstüne bastın, ama artık iş işten geçti.", "Two idioms by meaning: \"you got it exactly right\" and \"it is too late now\"; nothing stepped on taken literally.", reviewed = false),
            Text("Dün gelmiş, ama evdekilerle görüşememiş.", "The hearsay form: apparently (reportedly) he or she came yesterday, but was not able to meet the people at home. One word unpacked: \"with those in the house\".", reviewed = false),
        ),
        "Ukrainian" to listOf(
            Text("Потяг до Львова відправляється о 8.15 з третьої колії.", plain("Lviv")),
            Text("Чи не міг би ти до п'ятниці дати мені знати, чи тобі зручно?", EVERYDAY),
            Text("Ти влучив у саме яблучко, але після бійки кулаками не махають.", "Two figures by meaning: \"you got it exactly right\" and \"it is too late to act now\"; no apple or fists after a fight taken literally.", reviewed = false),
            Text("Він ходив до крамниці, але хліба так і не купив; каже, що нібито все розібрали.", "\"Ходив\": he went to the shop and came back. \"Так і не купив\": he never did buy bread. \"Нібито\": he says it was supposedly all sold out.", reviewed = false),
        ),
    )

    /** Each language's texts: the four levels, and the prose passage where there is one. */
    val TEXTS: Map<String, List<Text>> = BASE.mapValues { (l, t) -> t + listOfNotNull(PROSE[l]) }

    /** The languages with texts: Translate's own list. */
    val LANGUAGES: List<String> = TEXTS.keys.sorted()
}
