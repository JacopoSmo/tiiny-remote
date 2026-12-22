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
 * [Text.reviewed] false: an idiom or hard-case text in a language where the app's author couldn't have it confirmed
 * by a speaker or a second source; shown as "unreviewed" beside its marks.
 */
object TranslateTexts {
    class Text(val text: String, val key: String, val reviewed: Boolean = true)

    val LEVELS = listOf("Plain", "Everyday", "Idioms", "Hard case")

    /** What each level tests, for the ⓘ page. */
    val LEVEL_NOTES = listOf(
        "Plain: vocabulary and grammar, nothing hidden. Every fact must be there: place, time, platform.",
        "Everyday message: tone and register, the way people really write. Natural wording, not word for word.",
        "Idioms and figures: meaning over words. An idiom is carried by its meaning, unless the target language has a matching one.",
        "The hard case of that language: what it makes difficult, such as German compounds, English understatement or a Japanese subject left unsaid.",
    )

    private const val EVERYDAY = "A polite, informal request among friends: to be told by Friday whether it suits the other person. Natural wording, not word for word."
    private fun plain(city: String) = "Every fact is there: a train, to $city, at 8.15, from platform (or track) 3."

    val TEXTS: Map<String, List<Text>> = mapOf(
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
            Text("Could you let me know by Friday whether that works for you?", EVERYDAY),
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
            Text("Könntest du mir bis Freitag kurz Bescheid geben, ob es bei dir klappt?", EVERYDAY),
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
            Text("Ojalá hubiera venido antes; la abuelita le había guardado un cafecito.", "The subjunctive wish: if only he (or she) had come earlier. The diminutives carry affection: granny had kept a little coffee for him (or her)."),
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

    /** The languages with texts: Translate's own list. */
    val LANGUAGES: List<String> = TEXTS.keys.sorted()
}
