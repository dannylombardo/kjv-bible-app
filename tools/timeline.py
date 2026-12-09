"""Bible timeline and journeys for bible.dat.

Dated events, reigns and lifetimes come from Theographic Bible Metadata
(https://github.com/robertrouse/theographic-bible-metadata, CC BY-SA 4.0), which follows
Ussher's chronology (the dates printed in the margins of older KJV Bibles).
Eras, prophets, book dates, the kings' verdicts and the journeys are written here.

Years are astronomical: 1 BC is year 0, 4004 BC is -4003, AD 30 is 30.
"""
import json
import math
import os
import re


def BC(n):
    return 1 - n


def AD(n):
    return n


SCHEMA = """
CREATE TABLE tl_item(id INTEGER PRIMARY KEY, kind TEXT NOT NULL, title TEXT NOT NULL,
  start REAL NOT NULL, end REAL NOT NULL, verse INTEGER NOT NULL, place INTEGER NOT NULL,
  note TEXT NOT NULL, tag TEXT NOT NULL, w_start REAL NOT NULL, w_end REAL NOT NULL, parent INTEGER NOT NULL);
CREATE INDEX tl_item_kind ON tl_item(kind, start);
CREATE TABLE tl_verse(verse INTEGER NOT NULL, item INTEGER NOT NULL);
CREATE INDEX tl_verse_v ON tl_verse(verse);
CREATE TABLE journey(id INTEGER PRIMARY KEY, name TEXT NOT NULL, about TEXT NOT NULL, color TEXT NOT NULL,
  start REAL NOT NULL, end REAL NOT NULL, verse INTEGER NOT NULL);
CREATE TABLE journey_stop(journey INTEGER NOT NULL, seq INTEGER NOT NULL, name TEXT NOT NULL,
  lat REAL NOT NULL, lon REAL NOT NULL, verse INTEGER NOT NULL, place INTEGER NOT NULL, note TEXT NOT NULL);
CREATE INDEX journey_stop_v ON journey_stop(verse);
"""

ERAS = [
    ("Creation to the Flood", BC(4004), BC(2348), "Gen.1.1", "From the creation of the world to Noah's flood."),
    ("After the Flood", BC(2348), BC(1921), "Gen.8.15", "Noah's sons, the tower of Babel and the nations."),
    ("The Patriarchs", BC(1921), BC(1706), "Gen.12.1", "Abraham, Isaac, Jacob and Joseph in Canaan."),
    ("Israel in Egypt", BC(1706), BC(1491), "Gen.46.1", "From Jacob going down into Egypt to the Exodus."),
    ("Exodus & Wilderness", BC(1491), BC(1451), "Exo.12.31", "Out of Egypt, the law at Sinai and forty years in the wilderness."),
    ("Conquest & Judges", BC(1451), BC(1095), "Jos.1.1", "Joshua takes the land; the judges rule until Saul."),
    ("United Kingdom", BC(1095), BC(975), "1Sa.10.1", "Saul, David and Solomon reign over all Israel."),
    ("Divided Kingdom", BC(975), BC(586), "1Ki.12.16", "Israel in the north and Judah in the south, until Jerusalem falls."),
    ("Exile in Babylon", BC(586), BC(536), "2Ki.25.8", "Judah captive in Babylon for seventy years."),
    ("Return & Rebuilding", BC(536), BC(400), "Ezr.1.1", "The temple and walls of Jerusalem rebuilt."),
    ("Between the Testaments", BC(400), BC(4), "Mal.4.5", "Four hundred years from Malachi to John the Baptist."),
    ("Life of Christ", BC(4), AD(30), "Mat.1.18", "The birth, ministry, death and resurrection of Jesus Christ."),
    ("The Early Church", AD(30), AD(100), "Act.2.1", "From Pentecost to the Revelation given to John."),
]

# Things still to come have no dates. They are stored as years after FUTURE (the
# catching away of the church is FUTURE + 0) and the app shows them as "Future".
FUTURE = 10000.0
ETERNITY = FUTURE + 1120  # drawn as the end of the chart; shown as "for ever"


def F(n):
    return FUTURE + n


FUTURE_ERAS = [
    ("The Church Age", AD(100), F(0), "Eph.3.2", "The dispensation of the grace of God continues today, until the Lord comes for his church."),
    ("The Tribulation", F(0), F(7), "Mat.24.21", "Daniel's seventieth week: seven years of trouble, the last half the great tribulation."),
    ("The Millennium", F(7), F(1007), "Rev.20.4", "Christ reigns on the earth a thousand years while Satan is bound."),
    ("Eternity", F(1008), ETERNITY, "Rev.21.1", "A new heaven and a new earth, wherein dwelleth righteousness."),
]

# (title, start, end, verse, note). Order follows the plain reading of the prophecies.
FUTURE_EVENTS = [
    ("The Lord comes for his church", F(0), F(0), "1Th.4.16", "The dead in Christ rise first; then we which are alive are caught up to meet the Lord in the air."),
    ("Judgment seat of Christ", F(0.5), F(0.5), "2Co.5.10", "Believers' works judged and rewarded."),
    ("The Antichrist confirms the covenant", F(0.1), F(0.1), "Dan.9.27", "He confirms the covenant with many for one week."),
    ("The two witnesses prophesy", F(0.2), F(3.5), "Rev.11.3", "A thousand two hundred and threescore days in Jerusalem."),
    ("The seals, trumpets and vials", F(1), F(7), "Rev.6.1", "God's judgments on the earth."),
    ("Abomination of desolation", F(3.5), F(3.5), "Mat.24.15", "The covenant broken in the midst of the week; the great tribulation begins."),
    ("The great tribulation", F(3.5), F(7), "Mat.24.21", "Such as was not since the beginning of the world."),
    ("Babylon the great is fallen", F(6.8), F(6.8), "Rev.18.2", ""),
    ("Marriage of the Lamb", F(6.9), F(6.9), "Rev.19.7", ""),
    ("Battle of Armageddon", F(7), F(7), "Rev.16.16", ""),
    ("Christ returns in glory", F(7), F(7), "Rev.19.11", "His feet shall stand in that day upon the mount of Olives (Zechariah 14:4)."),
    ("Satan bound a thousand years", F(7), F(7), "Rev.20.2", ""),
    ("Christ reigns on David's throne", F(7.1), F(1007), "Isa.9.7", "Of the increase of his government and peace there shall be no end."),
    ("Satan loosed; Gog and Magog", F(1007), F(1007), "Rev.20.7", "Fire comes down from God out of heaven."),
    ("The great white throne", F(1007.5), F(1007.5), "Rev.20.11", "The dead judged according to their works."),
    ("The earth burned up", F(1007.7), F(1007.7), "2Pe.3.10", "The heavens shall pass away with a great noise."),
    ("New heaven and new earth", F(1008), F(1008), "Rev.21.1", "The holy city, new Jerusalem, comes down from God out of heaven."),
]

# The seven dispensations, as commonly taught from the KJV (Ephesians 1:10, 3:2).
DISPENSATIONS = [
    ("Innocence", BC(4004), BC(4004), "Gen.2.16", "Man in the garden, until the fall."),
    ("Conscience", BC(4004), BC(2348), "Gen.3.23", "From the fall to the flood."),
    ("Human Government", BC(2348), BC(1921), "Gen.9.6", "From the flood to the call of Abraham."),
    ("Promise", BC(1921), BC(1491), "Gen.12.1", "From Abraham to the law given at Sinai."),
    ("Law", BC(1491), AD(30), "Exo.19.5", "From Sinai to the cross."),
    ("Grace", AD(30), F(0), "Eph.3.2", "The dispensation of the grace of God, from Pentecost until the Lord comes for his church."),
    ("Kingdom", F(7), F(1007), "Eph.1.10", "The dispensation of the fulness of times: Christ's thousand-year reign."),
]

# KJV verdicts: "did that which was right in the sight of the LORD" or "did evil".
RIGHT = {"Asa", "Jehoshaphat", "Joash", "Amaziah", "Uzziah", "Jotham", "Hezekiah", "Josiah", "David"}
NO_VERDICT = {"Shallum", "Tibni", "Zimri", "Saul", "Solomon"}

PROPHETS = [
    ("Samuel", BC(1141), BC(1060), "1Sa.3.20"), ("Nathan", BC(1042), BC(1015), "2Sa.7.2"),
    ("Elijah", BC(910), BC(896), "1Ki.17.1"), ("Elisha", BC(896), BC(838), "2Ki.2.15"),
    ("Jonah", BC(862), BC(860), "Jon.1.1"), ("Joel", BC(800), BC(798), "Jol.1.1"),
    ("Amos", BC(787), BC(785), "Amo.1.1"), ("Hosea", BC(785), BC(725), "Hos.1.1"),
    ("Isaiah", BC(760), BC(698), "Isa.1.1"), ("Micah", BC(750), BC(710), "Mic.1.1"),
    ("Nahum", BC(713), BC(711), "Nam.1.1"), ("Zephaniah", BC(630), BC(628), "Zep.1.1"),
    ("Jeremiah", BC(629), BC(586), "Jer.1.1"), ("Habakkuk", BC(626), BC(624), "Hab.1.1"),
    ("Daniel", BC(606), BC(534), "Dan.1.1"), ("Ezekiel", BC(595), BC(574), "Ezk.1.1"),
    ("Obadiah", BC(587), BC(585), "Oba.1.1"), ("Haggai", BC(520), BC(518), "Hag.1.1"),
    ("Zechariah", BC(520), BC(487), "Zec.1.1"), ("Malachi", BC(397), BC(395), "Mal.1.1"),
    ("John the Baptist", AD(26), AD(28), "Mat.3.1"),
]

# Book id: (written from, written to, events from, events to, writer). Traditional dates.
BOOK_DATES = {
    1: (BC(1491), BC(1451), BC(4004), BC(1635), "Moses"),
    2: (BC(1491), BC(1451), BC(1635), BC(1490), "Moses"),
    3: (BC(1490), BC(1490), BC(1490), BC(1490), "Moses"),
    4: (BC(1452), BC(1451), BC(1490), BC(1451), "Moses"),
    5: (BC(1451), BC(1451), BC(1451), BC(1451), "Moses"),
    6: (BC(1427), BC(1426), BC(1451), BC(1426), "Joshua"),
    7: (BC(1050), BC(1043), BC(1425), BC(1120), "Samuel"),
    8: (BC(1050), BC(1000), BC(1312), BC(1302), "Samuel"),
    9: (BC(1000), BC(930), BC(1171), BC(1056), "Samuel, Nathan and Gad"),
    10: (BC(1000), BC(930), BC(1056), BC(1017), "Nathan and Gad"),
    11: (BC(570), BC(560), BC(1015), BC(897), "Jeremiah (traditionally)"),
    12: (BC(570), BC(560), BC(896), BC(562), "Jeremiah (traditionally)"),
    13: (BC(450), BC(430), BC(4004), BC(1015), "Ezra (traditionally)"),
    14: (BC(450), BC(430), BC(1015), BC(536), "Ezra (traditionally)"),
    15: (BC(457), BC(440), BC(536), BC(457), "Ezra"),
    16: (BC(433), BC(420), BC(445), BC(433), "Nehemiah"),
    17: (BC(465), BC(440), BC(483), BC(473), "Mordecai (traditionally)"),
    18: (BC(1520), BC(1480), BC(1520), BC(1520), "Unknown (perhaps Job or Moses)"),
    19: (BC(1451), BC(500), BC(1451), BC(500), "David, Asaph, the sons of Korah, Moses and others"),
    20: (BC(1000), BC(700), BC(1000), BC(700), "Solomon, Agur and Lemuel"),
    21: (BC(977), BC(975), BC(977), BC(975), "Solomon"),
    22: (BC(1014), BC(1013), BC(1014), BC(1013), "Solomon"),
    23: (BC(760), BC(698), BC(760), BC(698), "Isaiah"),
    24: (BC(629), BC(586), BC(629), BC(586), "Jeremiah"),
    25: (BC(586), BC(586), BC(586), BC(586), "Jeremiah"),
    26: (BC(595), BC(574), BC(595), BC(574), "Ezekiel"),
    27: (BC(606), BC(534), BC(606), BC(534), "Daniel"),
    28: (BC(785), BC(725), BC(785), BC(725), "Hosea"),
    29: (BC(800), BC(800), BC(800), BC(800), "Joel"),
    30: (BC(787), BC(787), BC(787), BC(787), "Amos"),
    31: (BC(587), BC(587), BC(587), BC(587), "Obadiah"),
    32: (BC(862), BC(862), BC(862), BC(862), "Jonah"),
    33: (BC(750), BC(710), BC(750), BC(710), "Micah"),
    34: (BC(713), BC(713), BC(713), BC(713), "Nahum"),
    35: (BC(626), BC(626), BC(626), BC(626), "Habakkuk"),
    36: (BC(630), BC(630), BC(630), BC(630), "Zephaniah"),
    37: (BC(520), BC(520), BC(520), BC(520), "Haggai"),
    38: (BC(520), BC(487), BC(520), BC(518), "Zechariah"),
    39: (BC(397), BC(397), BC(397), BC(397), "Malachi"),
    40: (AD(50), AD(60), BC(4), AD(30), "Matthew"),
    41: (AD(55), AD(65), AD(26), AD(30), "Mark"),
    42: (AD(60), AD(62), BC(5), AD(30), "Luke"),
    43: (AD(85), AD(90), AD(26), AD(30), "John"),
    44: (AD(62), AD(63), AD(30), AD(62), "Luke"),
    45: (AD(57), AD(57), AD(57), AD(57), "Paul"),
    46: (AD(55), AD(55), AD(55), AD(55), "Paul"),
    47: (AD(56), AD(56), AD(56), AD(56), "Paul"),
    48: (AD(49), AD(49), AD(49), AD(49), "Paul"),
    49: (AD(61), AD(61), AD(61), AD(61), "Paul (from prison in Rome)"),
    50: (AD(62), AD(62), AD(62), AD(62), "Paul (from prison in Rome)"),
    51: (AD(61), AD(61), AD(61), AD(61), "Paul (from prison in Rome)"),
    52: (AD(51), AD(51), AD(51), AD(51), "Paul"),
    53: (AD(51), AD(52), AD(51), AD(52), "Paul"),
    54: (AD(63), AD(64), AD(63), AD(64), "Paul"),
    55: (AD(67), AD(67), AD(67), AD(67), "Paul (his last letter)"),
    56: (AD(64), AD(64), AD(64), AD(64), "Paul"),
    57: (AD(61), AD(61), AD(61), AD(61), "Paul (from prison in Rome)"),
    58: (AD(64), AD(68), AD(64), AD(68), "Paul (traditionally)"),
    59: (AD(45), AD(50), AD(45), AD(50), "James, the Lord's brother"),
    60: (AD(64), AD(64), AD(64), AD(64), "Peter"),
    61: (AD(66), AD(67), AD(66), AD(67), "Peter"),
    62: (AD(90), AD(95), AD(90), AD(95), "John"),
    63: (AD(90), AD(95), AD(90), AD(95), "John"),
    64: (AD(90), AD(95), AD(90), AD(95), "John"),
    65: (AD(68), AD(68), AD(68), AD(68), "Jude"),
    66: (AD(96), AD(96), AD(96), AD(96), "John, on Patmos"),
}

# Coordinates for stops that Theographic doesn't name, or names for another place.
COORDS = {
    "Pihahiroth": (30.02, 32.55), "Kibrothhattaavah": (28.93, 34.15), "Eziongeber": (29.54, 34.98),
    "Mount Hor": (30.32, 35.41), "Dibongad": (31.50, 35.78), "Shushan": (32.19, 48.26),
    "Bethabara": (31.84, 35.55), "Gadara": (32.655, 35.68), "Samothracia": (40.48, 25.53),
    "Cenchrea": (37.88, 22.99), "Mount Carmel": (32.672, 35.087), "Jezreel": (32.557, 35.329),
    "Ije-abarim": (30.95, 35.73), "Wilderness of Judaea": (31.55, 35.30), "Mount Sinai": (28.539, 33.973),
    "Sea of Galilee": (32.83, 35.59), "Mount Moriah": (31.7776, 35.2353), "Shalem": (32.2135, 35.2821),
    "Egypt": (30.05, 31.25), "Galatia and Phrygia": (38.6, 31.8), "Greece": (37.9, 22.88),
    "Bethel": (31.9283, 35.2383), "Arabia": (29.0, 35.5), "Antioch (Syria)": (36.2267, 36.1717), "Antioch (Pisidia)": (38.3054, 31.1899), "Kadeshbarnea": (30.643, 34.414), "Red sea crossing": (29.95, 32.58),
}

JOURNEYS = [
    ("Abraham", "From Ur of the Chaldees to the land God promised.", "#C0841A", [
        ("Ur of the Chaldees", "Gen.11.31", "Terah takes Abram, Sarai and Lot out of Ur"),
        ("Haran", "Gen.11.31", "They dwell in Haran; Terah dies"),
        ("Shechem", "Gen.12.6", "The LORD appears: unto thy seed will I give this land"),
        ("Bethel", "Gen.12.8", "Abram builds an altar between Bethel and Ai"),
        ("Egypt", "Gen.12.10", "Famine drives Abram down into Egypt"),
        ("Bethel", "Gen.13.3", "Back to the altar; Lot chooses the plain of Jordan"),
        ("Hebron", "Gen.13.18", "Abram dwells in the plain of Mamre"),
        ("Gerar", "Gen.20.1", "Abraham sojourns in Gerar"),
        ("Beersheba", "Gen.21.31", "The well of the oath; Isaac is weaned"),
        ("Mount Moriah", "Gen.22.2", "God provides a lamb in Isaac's stead"),
        ("Hebron", "Gen.23.19", "Sarah buried in the cave of Machpelah"),
    ]),
    ("Jacob", "Jacob flees to Haran and returns as Israel.", "#8E6C3A", [
        ("Beersheba", "Gen.28.10", "Jacob flees from Esau"),
        ("Bethel", "Gen.28.19", "The ladder reaching to heaven"),
        ("Haran", "Gen.29.4", "Jacob serves Laban for Rachel and Leah"),
        ("Mizpah", "Gen.31.49", "The LORD watch between me and thee"),
        ("Mahanaim", "Gen.32.2", "The angels of God meet him"),
        ("Peniel", "Gen.32.30", "Jacob wrestles and is named Israel"),
        ("Succoth", "Gen.33.17", "Jacob builds booths"),
        ("Shalem", "Gen.33.18", "He comes to the city of Shechem"),
        ("Bethel", "Gen.35.6", "God appears again and blesses him"),
        ("Bethlehem", "Gen.35.19", "Rachel dies on the way to Ephrath"),
        ("Hebron", "Gen.35.27", "Jacob comes to Isaac his father"),
        ("Beersheba", "Gen.46.1", "Israel offers sacrifices on the way to Egypt"),
        ("Goshen", "Gen.46.28", "Jacob sees Joseph again"),
    ]),
    ("Joseph", "Sold by his brothers and carried into Egypt.", "#A0522D", [
        ("Hebron", "Gen.37.14", "Jacob sends Joseph to his brothers"),
        ("Shechem", "Gen.37.14", "Joseph looks for his brothers"),
        ("Dothan", "Gen.37.17", "Sold to the Ishmeelites for twenty pieces of silver"),
        ("Egypt", "Gen.37.36", "Sold to Potiphar, captain of Pharaoh's guard"),
    ]),
    ("The Exodus & the Wilderness", "From Rameses through the Red sea to Sinai, forty years in the wilderness, and over Jordan.", "#1E6FB8", [
        ("Rameses", "Exo.12.37", "The children of Israel journey from Rameses"),
        ("Succoth", "Exo.12.37", "About six hundred thousand on foot"),
        ("Etham", "Exo.13.20", "In the edge of the wilderness; the pillar of cloud and fire"),
        ("Pihahiroth", "Exo.14.2", "Encamped by the sea"),
        ("Red sea crossing", "Exo.14.22", "On dry ground through the midst of the sea"),
        ("Marah", "Exo.15.23", "The bitter waters made sweet"),
        ("Elim", "Exo.15.27", "Twelve wells and threescore and ten palm trees"),
        ("Sin", "Exo.16.1", "Manna from heaven"),
        ("Rephidim", "Exo.17.1", "Water from the rock; Amalek defeated"),
        ("Mount Sinai", "Exo.19.1", "The law given; the tabernacle built"),
        ("Kibrothhattaavah", "Num.11.34", "The graves of lust"),
        ("Hazeroth", "Num.11.35", "Miriam's leprosy"),
        ("Kadeshbarnea", "Num.13.26", "The spies return; forty years of wandering decreed"),
        ("Eziongeber", "Num.33.35", "By the shore of the Red sea"),
        ("Kadesh", "Num.20.1", "Miriam dies; Moses strikes the rock"),
        ("Mount Hor", "Num.20.22", "Aaron dies"),
        ("Oboth", "Num.21.10", "After the brasen serpent"),
        ("Ije-abarim", "Num.21.11", "In the border of Moab"),
        ("Dibongad", "Num.33.45", "Through the land of Moab"),
        ("Nebo", "Deu.34.1", "Moses sees the land and dies"),
        ("Gilgal", "Jos.4.19", "Over Jordan on dry ground"),
        ("Jericho", "Jos.6.20", "The walls fall down flat"),
    ]),
    ("Joshua's conquest", "Joshua leads Israel into Canaan.", "#2E7D32", [
        ("Gilgal", "Jos.5.9", "The camp after crossing Jordan"),
        ("Jericho", "Jos.6.20", "The walls fall"),
        ("Ai", "Jos.8.19", "Ai taken after Achan's sin is judged"),
        ("Shechem", "Jos.8.33", "The law read at Ebal and Gerizim"),
        ("Gibeon", "Jos.10.12", "Sun, stand thou still upon Gibeon"),
        ("Makkedah", "Jos.10.28", "The five kings in the cave"),
        ("Lachish", "Jos.10.32", "Lachish taken"),
        ("Hebron", "Jos.10.37", "Hebron taken"),
        ("Debir", "Jos.10.39", "Debir taken"),
        ("Hazor", "Jos.11.10", "Hazor, head of all those kingdoms, burnt"),
        ("Shiloh", "Jos.18.1", "The tabernacle set up; the land divided"),
    ]),
    ("David flees from Saul", "David hides from Saul until he is made king.", "#6A4C93", [
        ("Gibeah", "1Sa.19.10", "Saul's javelin; David escapes"),
        ("Ramah", "1Sa.19.18", "David flees to Samuel"),
        ("Nob", "1Sa.21.1", "The shewbread and Goliath's sword"),
        ("Gath", "1Sa.21.10", "David feigns madness before Achish"),
        ("Adullam", "1Sa.22.1", "The cave of Adullam"),
        ("Keilah", "1Sa.23.5", "David saves Keilah"),
        ("Ziph", "1Sa.23.14", "In the wilderness of Ziph"),
        ("Maon", "1Sa.23.24", "Saul pursues him in Maon"),
        ("Engedi", "1Sa.24.1", "David spares Saul in the cave"),
        ("Ziklag", "1Sa.27.6", "Achish gives David Ziklag"),
        ("Hebron", "2Sa.2.4", "Anointed king over Judah"),
        ("Jerusalem", "2Sa.5.7", "David takes the strong hold of Zion"),
    ]),
    ("Elijah", "Elijah's ministry, from the drought to the chariot of fire.", "#D84315", [
        ("Tishbe", "1Ki.17.1", "Elijah the Tishbite: no dew nor rain"),
        ("Cherith", "1Ki.17.5", "Fed by ravens at the brook"),
        ("Zarephath", "1Ki.17.10", "The widow's meal and oil; her son raised"),
        ("Mount Carmel", "1Ki.18.20", "Fire from heaven; the prophets of Baal"),
        ("Jezreel", "1Ki.18.46", "Elijah runs before Ahab"),
        ("Beersheba", "1Ki.19.3", "Fleeing Jezebel"),
        ("Horeb", "1Ki.19.8", "The still small voice"),
        ("Abel-meholah", "1Ki.19.19", "Elisha called from the plough"),
        ("Gilgal", "2Ki.2.1", "The last journey begins"),
        ("Bethel", "2Ki.2.2", "The sons of the prophets"),
        ("Jericho", "2Ki.2.4", ""),
        ("Jordan", "2Ki.2.11", "Taken up by a whirlwind into heaven"),
    ]),
    ("Jonah", "Jonah flees from the LORD, then preaches to Nineveh.", "#00838F", [
        ("Joppa", "Jon.1.3", "Jonah takes a ship to flee to Tarshish"),
        ("Nineveh", "Jon.3.3", "Yet forty days, and Nineveh shall be overthrown"),
    ]),
    ("Into exile", "Judah carried away to Babylon.", "#5D4037", [
        ("Jerusalem", "2Ki.25.1", "Nebuchadnezzar besieges Jerusalem"),
        ("Jericho", "2Ki.25.5", "Zedekiah overtaken in the plains of Jericho"),
        ("Riblah", "2Ki.25.6", "Zedekiah judged; his eyes put out"),
        ("Babylon", "2Ki.25.7", "Carried to Babylon"),
        ("Chebar", "Ezk.1.1", "Ezekiel's visions among the captives"),
    ]),
    ("The return from exile", "Cyrus lets the Jews return; Ezra and Nehemiah follow.", "#558B2F", [
        ("Babylon", "Ezr.1.11", "Zerubbabel brings back the vessels of the temple"),
        ("Jerusalem", "Ezr.3.10", "The foundation of the temple laid"),
        ("Ahava", "Ezr.8.15", "Ezra gathers the people by the river"),
        ("Jerusalem", "Ezr.8.32", "Ezra comes to Jerusalem"),
        ("Shushan", "Neh.1.1", "Nehemiah in the palace"),
        ("Jerusalem", "Neh.2.11", "Nehemiah rebuilds the wall"),
    ]),
    ("Jesus' birth and childhood", "From Nazareth to Bethlehem, into Egypt and home again.", "#C62828", [
        ("Nazareth", "Luk.1.26", "Gabriel sent to Mary"),
        ("Bethlehem", "Luk.2.4", "Born in the city of David"),
        ("Jerusalem", "Luk.2.22", "Presented in the temple"),
        ("Egypt", "Mat.2.14", "Out of Egypt have I called my son"),
        ("Nazareth", "Mat.2.23", "He shall be called a Nazarene"),
        ("Jerusalem", "Luk.2.46", "In the temple at twelve years old"),
        ("Nazareth", "Luk.2.51", "Subject unto them"),
    ]),
    ("Jesus' ministry", "From his baptism to the cross, the empty tomb and the ascension.", "#B71C1C", [
        ("Nazareth", "Mrk.1.9", "Jesus comes from Nazareth"),
        ("Bethabara", "Jhn.1.28", "Baptized of John in Jordan"),
        ("Wilderness of Judaea", "Mat.4.1", "Tempted of the devil forty days"),
        ("Cana", "Jhn.2.1", "Water made wine"),
        ("Capernaum", "Jhn.2.12", ""),
        ("Jerusalem", "Jhn.2.13", "Cleanses the temple; Nicodemus"),
        ("Sychar", "Jhn.4.5", "The woman at the well"),
        ("Cana", "Jhn.4.46", "The nobleman's son healed"),
        ("Nazareth", "Luk.4.16", "Rejected at Nazareth"),
        ("Capernaum", "Luk.4.31", "Dwells at Capernaum; teaches on the sabbath"),
        ("Nain", "Luk.7.11", "The widow's son raised"),
        ("Gadara", "Mrk.5.1", "Legion cast out"),
        ("Bethsaida", "Luk.9.10", "Five thousand fed"),
        ("Tyre", "Mat.15.21", "The woman of Canaan"),
        ("Caesarea Philippi", "Mat.16.13", "Thou art the Christ, the Son of the living God"),
        ("Capernaum", "Mat.17.24", "The tribute money"),
        ("Jericho", "Luk.19.1", "Zacchaeus"),
        ("Bethany", "Jhn.12.1", "Supper at Bethany; Mary anoints him"),
        ("Jerusalem", "Mat.21.10", "The triumphal entry"),
        ("Gethsemane", "Mat.26.36", "Not my will, but thine"),
        ("Golgotha", "Jhn.19.17", "Crucified for our sins"),
        ("Emmaus", "Luk.24.13", "The risen Lord walks with two disciples"),
        ("Sea of Galilee", "Jhn.21.1", "Feed my sheep"),
        ("Bethany", "Luk.24.50", "Carried up into heaven"),
    ]),
    ("Philip the evangelist", "Philip preaches Christ in Samaria and to the Ethiopian.", "#00897B", [
        ("Jerusalem", "Act.8.1", "Scattered by the persecution"),
        ("Samaria", "Act.8.5", "Preaches Christ in Samaria"),
        ("Gaza", "Act.8.26", "The Ethiopian eunuch baptized"),
        ("Azotus", "Act.8.40", "Found at Azotus"),
        ("Caesarea", "Act.8.40", "Preaching in all the cities"),
    ]),
    ("Peter", "Peter heals Aeneas, raises Dorcas and preaches to Cornelius.", "#3949AB", [
        ("Jerusalem", "Act.9.32", ""),
        ("Lydda", "Act.9.33", "Aeneas healed"),
        ("Joppa", "Act.9.40", "Tabitha raised; the vision of the sheet"),
        ("Caesarea", "Act.10.24", "The Gentiles receive the Holy Ghost"),
        ("Jerusalem", "Act.11.2", "Peter explains to the church"),
    ]),
    ("Saul's conversion", "From persecutor to apostle.", "#6D4C41", [
        ("Jerusalem", "Act.9.1", "Breathing out threatenings"),
        ("Damascus", "Act.9.3", "A light from heaven"),
        ("Arabia", "Gal.1.17", "Paul goes into Arabia"),
        ("Damascus", "Act.9.22", "Proves that this is very Christ"),
        ("Jerusalem", "Act.9.26", "Barnabas brings him to the apostles"),
        ("Caesarea", "Act.9.30", ""),
        ("Tarsus", "Act.9.30", "Sent home to Tarsus"),
        ("Antioch (Syria)", "Act.11.26", "Called Christians first in Antioch"),
    ]),
    ("Paul's first journey", "Paul and Barnabas to Cyprus and Galatia.", "#E65100", [
        ("Antioch (Syria)", "Act.13.1", "Separate me Barnabas and Saul"),
        ("Seleucia", "Act.13.4", ""),
        ("Salamis", "Act.13.5", "Preaching in the synagogues"),
        ("Paphos", "Act.13.6", "Elymas struck blind; the deputy believes"),
        ("Perga", "Act.13.13", "John Mark departs"),
        ("Antioch (Pisidia)", "Act.13.14", "Lo, we turn to the Gentiles"),
        ("Iconium", "Act.13.51", ""),
        ("Lystra", "Act.14.8", "The cripple healed; Paul stoned"),
        ("Derbe", "Act.14.20", ""),
        ("Lystra", "Act.14.21", "Confirming the souls of the disciples"),
        ("Iconium", "Act.14.21", ""),
        ("Antioch (Pisidia)", "Act.14.21", "Elders ordained in every church"),
        ("Perga", "Act.14.25", ""),
        ("Attalia", "Act.14.25", ""),
        ("Antioch (Syria)", "Act.14.26", "The door of faith opened to the Gentiles"),
    ]),
    ("Paul's second journey", "With Silas through Asia Minor into Europe.", "#F9A825", [
        ("Antioch (Syria)", "Act.15.35", ""),
        ("Derbe", "Act.16.1", ""),
        ("Lystra", "Act.16.1", "Timothy joins them"),
        ("Troas", "Act.16.8", "The vision: Come over into Macedonia"),
        ("Samothracia", "Act.16.11", ""),
        ("Neapolis", "Act.16.11", ""),
        ("Philippi", "Act.16.12", "Lydia; the jailer believes"),
        ("Amphipolis", "Act.17.1", ""),
        ("Apollonia", "Act.17.1", ""),
        ("Thessalonica", "Act.17.1", "Turned the world upside down"),
        ("Berea", "Act.17.10", "They searched the scriptures daily"),
        ("Athens", "Act.17.15", "The unknown God, Mars' hill"),
        ("Corinth", "Act.18.1", "Aquila and Priscilla; a year and six months"),
        ("Cenchrea", "Act.18.18", ""),
        ("Ephesus", "Act.18.19", ""),
        ("Caesarea", "Act.18.22", ""),
        ("Jerusalem", "Act.18.22", "Saluted the church"),
        ("Antioch (Syria)", "Act.18.22", ""),
    ]),
    ("Paul's third journey", "Ephesus, Macedonia and Greece, then to Jerusalem.", "#7CB342", [
        ("Antioch (Syria)", "Act.18.23", ""),
        ("Galatia and Phrygia", "Act.18.23", "Strengthening all the disciples"),
        ("Ephesus", "Act.19.1", "Two years; special miracles; the uproar"),
        ("Philippi", "Act.20.1", "Through Macedonia"),
        ("Greece", "Act.20.2", "Three months in Greece"),
        ("Philippi", "Act.20.6", ""),
        ("Troas", "Act.20.6", "Eutychus raised"),
        ("Assos", "Act.20.13", ""),
        ("Mitylene", "Act.20.14", ""),
        ("Chios", "Act.20.15", ""),
        ("Samos", "Act.20.15", ""),
        ("Miletus", "Act.20.15", "Farewell to the Ephesian elders"),
        ("Coos", "Act.21.1", ""),
        ("Rhodes", "Act.21.1", ""),
        ("Patara", "Act.21.1", ""),
        ("Tyre", "Act.21.3", ""),
        ("Ptolemais", "Act.21.7", ""),
        ("Caesarea", "Act.21.8", "Agabus foretells his bonds"),
        ("Jerusalem", "Act.21.17", "Arrested in the temple"),
    ]),
    ("Paul's voyage to Rome", "A prisoner appealing to Caesar; shipwrecked on Melita.", "#455A64", [
        ("Jerusalem", "Act.23.11", "Be of good cheer, Paul"),
        ("Caesarea", "Act.23.33", "Before Felix, Festus and Agrippa"),
        ("Sidon", "Act.27.3", ""),
        ("Myra", "Act.27.5", "A ship of Alexandria"),
        ("Cnidus", "Act.27.7", ""),
        ("Salmone", "Act.27.7", ""),
        ("Fair Havens", "Act.27.8", "Paul warns them"),
        ("Clauda", "Act.27.16", "Euroclydon"),
        ("Melita", "Act.28.1", "Shipwrecked; the viper shaken off"),
        ("Syracuse", "Act.28.12", ""),
        ("Rhegium", "Act.28.13", ""),
        ("Puteoli", "Act.28.13", ""),
        ("Appii forum", "Act.28.15", ""),
        ("Three taverns", "Act.28.15", ""),
        ("Rome", "Act.28.16", "Two whole years in his own hired house"),
    ]),
]

JOURNEY_DATES = {
    "Abraham": (BC(1921), BC(1872)), "Jacob": (BC(1760), BC(1706)), "Joseph": (BC(1728), BC(1728)),
    "The Exodus & the Wilderness": (BC(1491), BC(1451)), "Joshua's conquest": (BC(1451), BC(1444)),
    "David flees from Saul": (BC(1062), BC(1048)), "Elijah": (BC(910), BC(896)), "Jonah": (BC(862), BC(862)),
    "Into exile": (BC(588), BC(586)), "The return from exile": (BC(536), BC(445)),
    "Jesus' birth and childhood": (BC(5), AD(9)), "Jesus' ministry": (AD(26), AD(30)),
    "Philip the evangelist": (AD(31), AD(33)), "Peter": (AD(35), AD(36)), "Saul's conversion": (AD(32), AD(44)),
    "Paul's first journey": (AD(45), AD(46)), "Paul's second journey": (AD(46), AD(49)),
    "Paul's third journey": (AD(50), AD(54)), "Paul's voyage to Rome": (AD(56), AD(57)),
}


def ref_id(book_id, ref):
    code, ch, v = ref.split(".")
    return book_id[code] * 1_000_000 + int(ch) * 1000 + int(v)


def parse_start(s):
    m = re.match(r"^(-?\d+)(?:-(\d\d)-(\d\d))?$", s.strip())
    y = int(m.group(1))
    if m.group(2):
        y += (int(m.group(2)) - 1) / 12 + (int(m.group(3)) - 1) / 365
    return float(y)


def parse_duration(s):
    years = 0.0
    for n, u in re.findall(r"(\d+)([YMD])", s or ""):
        years += int(n) * {"Y": 1, "M": 1 / 12, "D": 1 / 365}[u]
    return years


def vid(verse_sort):
    s = str(verse_sort)
    return int(s[0:2]) * 1_000_000 + int(s[2:5]) * 1000 + int(s[5:8])


def km(a, b):
    lat1, lon1 = map(math.radians, a)
    lat2, lon2 = map(math.radians, b)
    h = math.sin((lat2 - lat1) / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin((lon2 - lon1) / 2) ** 2
    return 6371 * 2 * math.asin(math.sqrt(h))


def load_timeline(db, folder, book_id):
    """Returns (items, journeys, stops)."""
    db.executescript(SCHEMA)
    ev = json.load(open(os.path.join(folder, "events.json")))
    places = json.load(open(os.path.join(folder, "places.json")))
    verses = json.load(open(os.path.join(folder, "verses.json")))
    vmap = {v["id"]: vid(v["fields"]["verseID"]) for v in verses}
    pmap = {}
    by_name = {}
    for p in places:
        f = p["fields"]
        try:
            ll = (float(f["latitude"]), float(f["longitude"]))
        except (KeyError, ValueError, TypeError):
            continue
        pmap[p["id"]] = (f["displayTitle"], ll)
        for k in ("kjvName", "displayTitle"):
            if f.get(k):
                by_name.setdefault(f[k].lower(), []).append(ll)
    ours = db.execute("SELECT id, name, lat, lon FROM places").fetchall()
    ours_by_name = {}
    for pid, name, lat, lon in ours:
        ours_by_name.setdefault(name.lower(), []).append((pid, (lat, lon)))

    def our_place(name, ll):
        best = None
        for pid, oll in ours_by_name.get(name.lower(), []):
            d = km(ll, oll)
            if d < 60 and (best is None or d < best[0]):
                best = (d, pid)
        return best[1] if best else 0

    next_id = [0]

    def add(kind, title, start, end, verse=0, place=0, note="", tag="", w=(0.0, 0.0), parent=0):
        next_id[0] += 1
        db.execute("INSERT INTO tl_item VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
                   (next_id[0], kind, title, start, max(end, start), verse, place, note, tag, w[0], w[1], parent))
        return next_id[0]

    for name, s, e, ref, about in ERAS + FUTURE_ERAS:
        add("era", name, s, e, ref_id(book_id, ref), note=about)
    for name, s, e, ref, about in DISPENSATIONS:
        add("dispensation", name, s, e, ref_id(book_id, ref), note=about)
    for name, s, e, ref, about in FUTURE_EVENTS:
        v = ref_id(book_id, ref)
        db.execute("INSERT INTO tl_verse VALUES(?,?)", (v, add("event", name, s, e, v, note=about, tag="future")))

    ids = {e["id"]: e for e in ev}
    kingdom = {}
    for e in ev:
        t = e["fields"]["title"]
        if t in ("Southern Kingdom (Judah)", "Northern Kingdom (Israel)", "United Kingdom"):
            kingdom[e["id"]] = {"Southern Kingdom (Judah)": "judah", "Northern Kingdom (Israel)": "israel", "United Kingdom": "united"}[t]

    rec_item = {}
    n_events = 0
    for e in sorted(ev, key=lambda e: e["fields"]["sortKey"]):
        f = e["fields"]
        t = f["title"].strip()
        start = parse_start(f["startDate"])
        end = start + parse_duration(f.get("duration"))
        parent = (f.get("partOf") or [None])[0]
        verse = vid(f["verseSort"]) if f.get("verseSort") else 0
        loc = next((pmap[l] for l in f.get("locations", []) if l in pmap), None)
        place = our_place(loc[0], loc[1]) if loc else 0
        note = (f.get("notes") or "").strip()
        if t.startswith("Lifetime of "):
            item = add("person", t[len("Lifetime of "):], start, end, verse, place, note)
        elif parent in kingdom and t.startswith("Reign of "):
            who = t[len("Reign of "):]
            short = who.split(" (")[0]
            verdict = "" if short in NO_VERDICT else ("right" if short in RIGHT else "evil")
            item = add(kingdom[parent], who, start, end, verse, place, note, verdict)
        elif parent in kingdom and t.startswith("Death of "):
            continue
        elif t in ("Southern Kingdom (Judah)", "Northern Kingdom (Israel)", "United Kingdom"):
            continue
        else:
            item = add("event", t, start, end, verse, place, note)
            n_events += 1
        rec_item[e["id"]] = item
        seen = set()
        for r in f.get("verses", []):
            v = vmap.get(r)
            if v and v not in seen:
                seen.add(v)
                db.execute("INSERT INTO tl_verse VALUES(?,?)", (v, item))
    # Saul, David and Solomon: Theographic dates the United Kingdom as a whole.
    for name, s, e, ref in (("Saul", BC(1095), BC(1055), "1Sa.10.1"), ("David", BC(1055), BC(1015), "2Sa.2.4"),
                            ("Solomon", BC(1015), BC(975), "1Ki.1.39")):
        if not db.execute("SELECT 1 FROM tl_item WHERE kind='united' AND title LIKE ?", (name + "%",)).fetchone():
            add("united", name, s, e, ref_id(book_id, ref), tag="" if name in NO_VERDICT else ("right" if name in RIGHT else "evil"))
    for name, s, e, ref in PROPHETS:
        add("prophet", name, s, e, ref_id(book_id, ref))
    names = dict(db.execute("SELECT id, name FROM books").fetchall())
    for b, (ws, we, es, ee, who) in BOOK_DATES.items():
        add("book", names[b], es, ee, b * 1_000_000 + 1001, note=who, tag=str(b), w=(ws, we))

    # Journeys
    nj = ns = 0
    missing = []
    for j, (name, about, color, stops) in enumerate(JOURNEYS, 1):
        s, e = JOURNEY_DATES[name]
        first = ref_id(book_id, stops[0][1])
        db.execute("INSERT INTO journey VALUES(?,?,?,?,?,?,?)", (j, name, about, color, s, e, first))
        prev = None
        for seq, (stop, ref, note) in enumerate(stops):
            if stop in COORDS:
                ll = COORDS[stop]
            else:
                cands = by_name.get(stop.lower(), [])
                if not cands:
                    missing.append(stop)
                    continue
                ll = min(cands, key=lambda c: km(c, prev) if prev else 0)
            prev = ll
            label = stop.replace(" crossing", "").replace("Kibrothhattaavah", "Kibroth-hattaavah").replace("Eziongeber", "Ezion-geber") \
                .replace("Dibongad", "Dibon-gad").replace("Pihahiroth", "Pi-hahiroth").replace("Kadeshbarnea", "Kadesh-barnea")
            if label == "Red sea":
                label = "The Red sea"
            label = label.replace("Antioch (Syria)", "Antioch").replace("Antioch (Pisidia)", "Antioch in Pisidia")
            db.execute("INSERT INTO journey_stop VALUES(?,?,?,?,?,?,?,?)",
                       (j, seq, label, ll[0], ll[1], ref_id(book_id, ref), our_place(stop.split(" (")[0], ll), note))
            ns += 1
        nj += 1
    if missing:
        raise SystemExit(f"journey stops without coordinates: {missing}")
    return next_id[0], n_events, nj, ns
