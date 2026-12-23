/// "Defending the KJV": history, manuscripts and what other versions do to particular verses.
/// The words are the same as the Android app's DefenseContent.kt.
import Foundation

private func v(_ book: Int, _ chapter: Int, _ verse: Int) -> Int { verseID(book, chapter, verse) }

public extension Defense {
    struct Passage: Identifiable, Hashable, Sendable {
        public let id: Int
        public let title: String
        public let note: String
        /// The last verse, for a passage longer than one verse; otherwise 0.
        public let end: Int
        init(_ id: Int, _ title: String, _ note: String, end: Int = 0) {
            self.id = id; self.title = title; self.note = note; self.end = end
        }
    }

    struct Topic: Identifiable, Hashable, Sendable {
        public let key: String
        public let title: String
        public let subtitle: String
        public let intro: String
        public let passages: [Passage]
        public var id: String { key }
        init(_ key: String, _ title: String, _ subtitle: String, _ intro: String, _ passages: [Passage]) {
            self.key = key; self.title = title; self.subtitle = subtitle; self.intro = intro; self.passages = passages
        }
    }

    struct HistoryEvent: Identifiable, Hashable, Sendable {
        public let year: String
        public let title: String
        public let text: String
        public var id: String { title }
        init(_ year: String, _ title: String, _ text: String) { self.year = year; self.title = title; self.text = text }
    }

    struct Argument: Identifiable, Hashable, Sendable {
        public let title: String
        public let text: String
        public let refs: [Int]
        public var id: String { title }
        init(_ title: String, _ text: String, _ refs: [Int] = []) { self.title = title; self.text = text; self.refs = refs }
    }

    /// Key words the comparison tracks, with how to show them. "" is whole verses left out.
    static let changeWords: [(key: String, label: String)] = [
        ("", "Removed verses"), ("blood", "blood"), ("jesus", "Jesus"), ("christ", "Christ"), ("lord", "Lord"), ("god", "God"),
        ("son", "Son"), ("begotten", "begotten"), ("firstborn", "firstborn"), ("spirit", "Spirit / Ghost"), ("father", "Father"),
        ("hell", "hell"), ("repent", "repent"), ("faith", "faith"), ("saved", "saved"), ("sins", "sins"), ("cross", "cross"),
        ("virgin", "virgin"), ("lucifer", "Lucifer"),
    ]
}

public enum Defense {
    public static let intro = "For over four hundred years the King James Bible has been the Bible of the English-speaking world. Every major modern version since 1881 is built on a different Greek text from the one the KJV translators used, and the differences are not only in style. Verses are removed, the blood is taken out, and titles of the Lord Jesus Christ are changed. This section shows the history, the manuscripts, and the verses themselves, with the KJV and two public domain modern versions side by side so you can see every change for yourself."

    public static let arguments: [Argument] = [
        Argument(
            "God promised to preserve his words",
            "The Bible says God would keep his words, not just their general ideas. The KJV stands in the line of the text that believers used, copied and read in the churches for centuries.",
            [v(19, 12, 6), v(19, 12, 7), v(40, 24, 35), v(60, 1, 25)],
        ),
        Argument(
            "It follows the text the churches used",
            "The KJV New Testament is translated from the Received Text, which agrees with the great body of Greek manuscripts copied and used through church history. Modern versions lean mainly on a few old manuscripts that disagree with the majority and often with each other.",
        ),
        Argument(
            "A word-for-word translation",
            "The translators kept close to the Hebrew and Greek, and printed words they had to add in italics so the reader can see them. Thee, thou and thy are singular and ye and you are plural, a distinction the original languages make and modern English has lost.",
        ),
        Argument(
            "Warnings against changing God's word",
            "Scripture warns against adding to or taking away from the words of God.",
            [v(5, 4, 2), v(20, 30, 6), v(66, 22, 18), v(66, 22, 19), v(47, 2, 17)],
        ),
    ]

    public static let history: [HistoryEvent] = [
        HistoryEvent("1382", "Wycliffe's Bible", "The first complete Bible in English, translated from the Latin Vulgate and copied by hand."),
        HistoryEvent("1516", "Erasmus prints the Greek New Testament",
            "The first published Greek New Testament. With the later editions of Stephanus (1550) and Beza, it became the Received Text (Textus Receptus)."),
        HistoryEvent("1524", "The Hebrew Masoretic Text",
            "Daniel Bomberg's Second Rabbinic Bible, edited by Jacob ben Chayyim (1524 to 1525), gave the Hebrew Old Testament text the KJV translators used."),
        HistoryEvent("1526", "Tyndale's New Testament",
            "William Tyndale translated the New Testament from Greek, the first printed in English. He was strangled and burned at the stake in 1536 for it. Much of his wording lives on in the KJV."),
        HistoryEvent("1535 to 1568", "Coverdale, Great, Geneva and Bishops' Bibles",
            "Coverdale gave the first complete printed English Bible (1535), followed by the Great Bible (1539), the Geneva Bible (1560) and the Bishops' Bible (1568)."),
        HistoryEvent("1604", "Hampton Court Conference",
            "John Rainolds proposed a new translation and King James I approved it. About 47 scholars worked in six companies at Westminster, Oxford and Cambridge, checking each other's work."),
        HistoryEvent("1611", "The Authorized Version",
            "Printed by Robert Barker. The translators worked from the Hebrew and Greek and compared every earlier English Bible."),
        HistoryEvent("1769", "The standard text",
            "Benjamin Blayney's Oxford edition standardized spelling and printing. It is the KJV text printed today."),
        HistoryEvent("1844 to 1859", "Codex Sinaiticus",
            "Constantin von Tischendorf took leaves from St. Catherine's Monastery at Mount Sinai in 1844, and the rest of the codex in 1859. It is full of corrections by many later hands."),
        HistoryEvent("1475 / 1800s", "Codex Vaticanus",
            "Kept in the Vatican Library (listed in its 1475 catalogue). It leaves out Mark 16:9 to 20, leaving a blank space where the ending would go."),
        HistoryEvent("1881", "Westcott and Hort, and the Revised Version",
            "B. F. Westcott and F. J. A. Hort published a new Greek text built mainly on Vaticanus and Sinaiticus, and the Revised Version followed it. Dean John Burgon answered them in The Revision Revised (1883)."),
        HistoryEvent("1901 to today", "The modern versions",
            "The ASV (1901), RSV (1952), NASB (1971), NIV (1978), ESV (2001), CSB and BSB all follow this critical text, now edited as Nestle-Aland and UBS."),
    ]

    public static let twoTexts = "There are over 5,800 Greek manuscripts of the New Testament. Most of them agree closely with each other. This family, often called the Byzantine or Majority text, was copied and read by Greek-speaking churches for over a thousand years, and the Received Text behind the KJV belongs to it.\n\nModern versions follow a critical text that gives most weight to a small number of old manuscripts from Egypt, chiefly Codex Vaticanus and Codex Sinaiticus. These two disagree with each other in thousands of places, and where they leave words out, every version built on them leaves them out too.\n\nIn the Old Testament the KJV follows the Hebrew Masoretic Text. Modern versions also start from the Masoretic Text, but sometimes replace its readings with the Greek Septuagint, the Dead Sea Scrolls, or a scholar's guess."

    public static let topics: [Topic] = [
        Topic(
            "blood", "The blood", "Where the blood of Christ is taken out or weakened",
            "Without shedding of blood is no remission (Hebrews 9:22). In these verses modern versions remove or soften what the KJV says about the blood of Jesus Christ and how he purged our sins.",
            [
                Passage(v(51, 1, 14), "\"Through his blood\" removed",
                    "Modern versions read \"in whom we have redemption, the forgiveness of sins\" and leave out \"through his blood\". The KJV keeps the price of our redemption in the verse."),
                Passage(v(66, 1, 5), "\"Washed\" becomes \"loosed\" or \"freed\"",
                    "The KJV says he washed us from our sins in his own blood. The ASV reads \"loosed\" and the NIV and BSB read \"freed\" or \"released\"."),
                Passage(v(58, 1, 3), "\"By himself\" removed",
                    "Most Greek manuscripts say he purged our sins by himself. Modern versions drop \"by himself\" and read \"provided purification\" or \"made purification\"."),
                Passage(v(40, 26, 28), "\"New testament\" becomes \"covenant\"",
                    "Most Greek manuscripts read the NEW testament in his blood. Modern versions drop \"new\"."),
                Passage(v(44, 20, 28), "\"Church of God\" becomes \"church of the Lord\"",
                    "The KJV says God purchased the church with his own blood, a plain statement that Jesus is God. The ASV changes it to \"the church of the Lord\"."),
            ],
        ),
        Topic(
            "jesus", "Who Jesus is", "His deity, virgin birth and titles",
            "These verses teach that Jesus Christ is God manifest in the flesh, the only begotten Son, born of a virgin, whose goings forth have been from everlasting. Modern versions change them.",
            [
                Passage(v(54, 3, 16), "\"God was manifest in the flesh\"",
                    "Most Greek manuscripts read \"God\". Modern versions read \"He\" or \"He who\", which removes one of the clearest verses on the deity of Christ."),
                Passage(v(43, 1, 18), "\"The only begotten Son\"",
                    "The NASB reads \"the only begotten God\" and the NIV and BSB \"the one and only Son, who is himself God\", following a few Egyptian manuscripts."),
                Passage(v(42, 2, 33), "\"Joseph\" becomes \"his father\"",
                    "Most Greek manuscripts read \"Joseph and his mother\". Modern versions call Joseph his father, which clouds the virgin birth."),
                Passage(v(42, 2, 43), "\"Joseph and his mother\" becomes \"his parents\"",
                    "The same change again: the KJV never calls Joseph the father of Jesus here."),
                Passage(v(40, 1, 25), "\"Her firstborn son\" shortened",
                    "Modern versions read only \"a son\" and drop \"her firstborn\"."),
                Passage(v(33, 5, 2), "\"From everlasting\"",
                    "The KJV says the ruler from Bethlehem has goings forth from everlasting, that is, he is eternal. The NIV reads \"from ancient times\"."),
                Passage(v(27, 3, 25), "\"The Son of God\" becomes \"a son of the gods\"",
                    "In the fire with Shadrach, Meshach and Abednego, the KJV says the fourth is like the Son of God. Modern versions read \"a son of the gods\"."),
                Passage(v(23, 14, 12), "\"Lucifer\" becomes \"day star\" or \"morning star\"",
                    "The KJV names Lucifer. Modern versions read \"day star\" or \"morning star\", a title the Lord Jesus gives himself in Revelation 22:16."),
                Passage(v(46, 15, 47), "\"The Lord from heaven\"",
                    "Most Greek manuscripts read \"the second man is the Lord from heaven\". Modern versions drop \"the Lord\"."),
                Passage(v(49, 3, 9), "\"Created all things by Jesus Christ\"",
                    "Most Greek manuscripts say God created all things by Jesus Christ. Modern versions drop \"by Jesus Christ\"."),
                Passage(v(48, 4, 7), "\"An heir of God through Christ\"",
                    "Modern versions read \"an heir through God\" and leave Christ out."),
                Passage(v(43, 6, 69), "\"That Christ, the Son of the living God\"",
                    "Peter's confession in most Greek manuscripts. Modern versions read \"the Holy One of God\"."),
                Passage(v(45, 14, 10), "\"The judgment seat of Christ\"",
                    "Most Greek manuscripts read \"of Christ\", and verse 11 then calls him Lord and God. Modern versions read \"of God\"."),
                Passage(v(42, 23, 42), "\"Lord, remember me\"",
                    "The thief on the cross called Jesus Lord. Modern versions drop \"Lord\"."),
                Passage(v(43, 3, 13), "\"The Son of man which is in heaven\"",
                    "Jesus said he was in heaven while speaking on earth, showing he is everywhere present. Modern versions drop \"which is in heaven\"."),
                Passage(v(40, 19, 17), "\"Why callest thou me good?\"",
                    "Jesus asks the young man why he calls him good, since none is good but God. Modern versions change the question to \"why do you ask me about what is good?\""),
                Passage(v(66, 1, 11), "\"I am Alpha and Omega, the first and the last\"",
                    "Modern versions remove these words of the Lord Jesus from Revelation 1:11."),
            ],
        ),
        Topic(
            "salvation", "Salvation and faith", "Verses about believing on Christ",
            "Some of the plainest verses on how to be saved are changed or removed.",
            [
                Passage(v(44, 8, 37), "The eunuch's confession removed",
                    "\"I believe that Jesus Christ is the Son of God.\" Modern versions remove the whole verse. Irenaeus quoted it around AD 180, long before Vaticanus and Sinaiticus were copied."),
                Passage(v(43, 6, 47), "\"Believeth on me\"",
                    "Most Greek manuscripts read \"on me\". Modern versions read only \"he who believes has eternal life\", without saying who to believe on."),
                Passage(v(40, 18, 11), "\"To save that which was lost\"",
                    "Removed from modern versions."),
                Passage(v(42, 9, 56), "\"Not come to destroy men's lives, but to save them\"",
                    "Modern versions remove these words of Jesus."),
                Passage(v(62, 5, 7), "The Father, the Word and the Holy Ghost",
                    "The clearest statement of the Trinity in Scripture. Modern versions remove it. KJV defenders point to Latin witnesses such as Cyprian (around AD 250) and to the Greek grammar of the passage, which reads awkwardly without it."),
            ],
        ),
        Topic(
            "words", "The words of Christ shortened", "Sayings of Jesus cut down",
            "In these places modern versions shorten what the Lord Jesus said.",
            [
                Passage(v(40, 5, 44), "\"Bless them that curse you\"",
                    "Most Greek manuscripts include \"bless them that curse you, do good to them that hate you\". Modern versions cut it."),
                Passage(v(40, 6, 13), "\"For thine is the kingdom\"",
                    "Most Greek manuscripts end the Lord's Prayer with \"For thine is the kingdom, and the power, and the glory, for ever. Amen.\" Modern versions remove it."),
                Passage(v(42, 4, 4), "\"But by every word of God\"",
                    "Jesus answered Satan with the word of God, and modern versions remove \"but by every word of God\"."),
                Passage(v(42, 11, 2), "The Lord's Prayer in Luke",
                    "Modern versions remove \"Our\", \"which art in heaven\" and \"Thy will be done, as in heaven, so in earth\"."),
                Passage(v(40, 20, 16), "\"Many be called, but few chosen\"",
                    "Removed here in modern versions."),
                Passage(v(40, 25, 13), "\"Wherein the Son of man cometh\"",
                    "Modern versions drop the Son of man's coming from the end of the verse."),
            ],
        ),
        Topic(
            "passages", "Passages put in brackets", "Whole passages marked as doubtful",
            "Modern versions print these passages but put them in brackets or add a note saying the earliest manuscripts do not have them, which tells readers they are not really Scripture.",
            [
                Passage(v(41, 16, 9), "The end of Mark (16:9 to 20)",
                    "The resurrection appearances and the great commission in Mark. Found in the great majority of Greek manuscripts and quoted by Irenaeus around AD 180. Vaticanus leaves a blank space where these verses belong, as if the copyist knew they existed.",
                    end: v(41, 16, 20)),
                Passage(v(43, 7, 53), "The woman taken in adultery (John 7:53 to 8:11)",
                    "Jerome kept it in the Latin Vulgate and wrote that it was found in many Greek and Latin manuscripts. Augustine wrote that some removed it because they feared it would be misused.",
                    end: v(43, 8, 11)),
            ],
        ),
    ]
}
