"""Turns Robinson (Greek) and OpenScriptures (Hebrew) morphology codes into plain English."""

G_POS = {"N": "Noun", "V": "Verb", "A": "Adjective", "T": "Article", "P": "Pronoun", "R": "Relative pronoun",
    "C": "Reciprocal pronoun", "D": "Demonstrative pronoun", "K": "Correlative pronoun", "I": "Interrogative pronoun",
    "X": "Indefinite pronoun", "Q": "Correlative/interrogative pronoun", "F": "Reflexive pronoun", "S": "Possessive pronoun",
    "ADV": "Adverb", "CONJ": "Conjunction", "PREP": "Preposition", "PRT": "Particle", "INJ": "Interjection",
    "COND": "Conditional", "HEB": "Hebrew word", "ARAM": "Aramaic word", "ADJ": "Adjective"}
G_CASE = {"N": "nominative", "G": "genitive", "D": "dative", "A": "accusative", "V": "vocative"}
G_NUM = {"S": "singular", "P": "plural"}
G_GENDER = {"M": "masculine", "F": "feminine", "N": "neuter"}
G_TENSE = {"P": "present", "I": "imperfect", "F": "future", "A": "aorist", "R": "perfect", "L": "pluperfect", "X": "no tense"}
G_VOICE = {"A": "active", "M": "middle", "P": "passive", "E": "middle or passive", "D": "middle deponent",
    "O": "passive deponent", "N": "middle or passive deponent", "Q": "impersonal active", "X": "no voice"}
G_MOOD = {"I": "indicative", "S": "subjunctive", "O": "optative", "M": "imperative", "N": "infinitive", "P": "participle",
    "R": "imperative participle"}
H_POS = {"A": "Adjective", "C": "Conjunction", "D": "Adverb", "N": "Noun", "P": "Pronoun", "R": "Preposition", "S": "Suffix",
    "T": "Particle", "V": "Verb"}
H_STEM = {"q": "Qal", "N": "Niphal", "p": "Piel", "P": "Pual", "h": "Hiphil", "H": "Hophal", "t": "Hithpael", "o": "Polel",
    "O": "Polal", "r": "Hithpolel", "m": "Poel", "M": "Poal", "k": "Palel", "K": "Pulal", "Q": "Qal passive", "l": "Pilpel",
    "L": "Polpal", "f": "Hithpalpel", "D": "Nithpael", "j": "Pealal", "i": "Pilel", "u": "Hothpaal", "c": "Tiphil",
    "v": "Hishtaphel", "w": "Nithpalel", "y": "Nithpoel", "z": "Hithpoel"}
H_CONJ = {"p": "perfect", "q": "sequential perfect", "i": "imperfect", "w": "sequential imperfect", "h": "cohortative",
    "j": "jussive", "v": "imperative", "r": "participle active", "s": "participle passive", "a": "infinitive absolute",
    "c": "infinitive construct"}
H_GENDER = {"m": "masculine", "f": "feminine", "b": "both genders", "c": "common"}
H_NUM = {"s": "singular", "p": "plural", "d": "dual"}
H_STATE = {"a": "absolute", "c": "construct", "d": "determined"}
H_PARTICLE = {"a": "affirmation", "d": "definite article", "e": "exhortation", "i": "interrogative", "j": "interjection",
    "m": "demonstrative", "n": "negative", "o": "direct object marker", "r": "relative"}

ORDINAL = {"1": "1st", "2": "2nd", "3": "3rd"}


def _pick(*pairs):
    """Looks up one letter per table and drops what is not there."""
    return [table[code] for code, table in pairs if code in table]


def _at(text, i):
    return text[i : i + 1]


def _person(text):
    return ([f"{ORDINAL.get(text[0], text[0])} person"], text[1:]) if text[:1].isdigit() else ([], text)


def describe(code: str, hebrew: bool) -> str:
    """`hebrew` says which language's codes these are: "A-NSM" is Greek, "AAmsd" is Aramaic."""
    if not code.strip():
        return ""
    return _hebrew(code) if hebrew else _greek(code)


def _greek(code):
    parts = code.split("-")
    head = parts[0]
    out = [G_POS.get(head) or G_POS.get(head[:1]) or head]
    if head == "V" and len(parts) > 1:
        tvm = parts[1].lstrip("0123456789")
        out += _pick((_at(tvm, 0), G_TENSE), (_at(tvm, 1), G_VOICE), (_at(tvm, 2), G_MOOD))
        rest = parts[2] if len(parts) > 2 else ""
        person, tail = _person(rest)
        out += person + (_pick((_at(tail, 0), G_NUM)) if person else _case(tail))
    elif len(parts) > 1:
        person, tail = _person(parts[1])
        out += person + _case(tail)
    return " · ".join(out)


def _case(p):
    return _pick((_at(p, 0), G_CASE), (_at(p, 1), G_NUM), (_at(p, 2), G_GENDER))


def _hebrew(code):
    lang = "Aramaic " if code[0] == "A" else ""
    return lang + "  +  ".join(filter(None, map(_segment, code[1:].split("/"))))


def _segment(seg):
    if not seg:
        return ""
    kind, sub = seg[0], _at(seg, 1)
    if kind not in H_POS:
        return seg
    if kind == "V":
        person, tail = _person(seg[3:])
        out = ["Verb", *_pick((sub, H_STEM), (_at(seg, 2), H_CONJ)), *person,
               *_pick((_at(tail, 0), H_GENDER), (_at(tail, 1), H_NUM), (_at(tail, 2), H_STATE))]
    elif kind == "T":
        out = [H_PARTICLE.get(sub, "Particle")]
    elif kind in "NA":
        name = {"p": "Proper noun", "g": "Gentilic noun"}.get(sub, "Noun") if kind == "N" else "Adjective"
        out = [name, *_pick((_at(seg, 2), H_GENDER), (_at(seg, 3), H_NUM), (_at(seg, 4), H_STATE))]
    elif kind in "SP":
        name = {"d": "Directional he", "h": "Paragogic he", "n": "Paragogic nun"}.get(sub, "Pronominal suffix") if kind == "S" else "Pronoun"
        person, tail = _person(seg[2:])
        out = [name, *person, *(_pick((_at(tail, 0), H_GENDER), (_at(tail, 1), H_NUM)) if person else [])]
    else:
        out = [H_POS[kind]]
    return " · ".join(out)
