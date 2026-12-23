/** Turns Robinson (Greek) and OpenScriptures (Hebrew) grammar codes into plain English. */
type Map1 = Record<string, string>;
const map = (s: string): Map1 => Object.fromEntries(s.split("|").map((p) => p.split("=") as [string, string]));

const gPos = map("N=Noun|V=Verb|A=Adjective|T=Article|P=Pronoun|R=Relative pronoun|C=Reciprocal pronoun|D=Demonstrative pronoun|K=Correlative pronoun|I=Interrogative pronoun|X=Indefinite pronoun|Q=Correlative/interrogative pronoun|F=Reflexive pronoun|S=Possessive pronoun|ADV=Adverb|CONJ=Conjunction|PREP=Preposition|PRT=Particle|INJ=Interjection|COND=Conditional|HEB=Hebrew word|ARAM=Aramaic word|ADJ=Adjective");
const gCase = map("N=nominative|G=genitive|D=dative|A=accusative|V=vocative");
const gNum = map("S=singular|P=plural");
const gGen = map("M=masculine|F=feminine|N=neuter");
const gTense = map("P=present|I=imperfect|F=future|A=aorist|R=perfect|L=pluperfect|X=no tense");
const gVoice = map("A=active|M=middle|P=passive|E=middle or passive|D=middle deponent|O=passive deponent|N=middle or passive deponent|Q=impersonal active|X=no voice");
const gMood = map("I=indicative|S=subjunctive|O=optative|M=imperative|N=infinitive|P=participle|R=imperative participle");
const hPos = map("A=Adjective|C=Conjunction|D=Adverb|N=Noun|P=Pronoun|R=Preposition|S=Suffix|T=Particle|V=Verb");
const hStem = map("q=Qal|N=Niphal|p=Piel|P=Pual|h=Hiphil|H=Hophal|t=Hithpael|o=Polel|O=Polal|r=Hithpolel|m=Poel|M=Poal|k=Palel|K=Pulal|Q=Qal passive|l=Pilpel|L=Polpal|f=Hithpalpel|D=Nithpael|j=Pealal|i=Pilel|u=Hothpaal|c=Tiphil|v=Hishtaphel|w=Nithpalel|y=Nithpoel|z=Hithpoel");
const hConj = map("p=perfect|q=sequential perfect|i=imperfect|w=sequential imperfect|h=cohortative|j=jussive|v=imperative|r=participle active|s=participle passive|a=infinitive absolute|c=infinitive construct");
const hGen = map("m=masculine|f=feminine|b=both genders|c=common");
const hNum = map("s=singular|p=plural|d=dual");
const hState = map("a=absolute|c=construct|d=determined");
const hParticle = map("a=affirmation|d=definite article|e=exhortation|i=interrogative|j=interjection|m=demonstrative|n=negative|o=direct object marker|r=relative");

const isDigit = (c?: string) => !!c && c >= "0" && c <= "9";
const person = (c: string) => `${{ "1": "1st", "2": "2nd", "3": "3rd" }[c] ?? c} person`;
/** Looks up each letter in turn and keeps the ones that mean something. */
const read = (s: string, ...maps: Map1[]) => maps.flatMap((m, i) => (s[i] && m[s[i]] ? [m[s[i]]] : []));
/** An optional person digit, then letters. */
const withPerson = (s: string, ...maps: Map1[]) => (isDigit(s[0]) ? [person(s[0]), ...read(s.slice(1), ...maps)] : read(s, ...maps));

function greek(code: string): string {
  const parts = code.split("-"), head = parts[0];
  const out = [gPos[head] ?? gPos[head[0]] ?? head];
  if (head === "V" && parts.length > 1) {
    out.push(...read(parts[1].replace(/^\d/, ""), gTense, gVoice, gMood));
    const p = parts[2];
    if (p) out.push(...(isDigit(p[0]) ? [person(p[0]), ...read(p.slice(1), gNum)] : read(p, gCase, gNum, gGen)));
  } else if (parts.length > 1) out.push(...withPerson(parts[1], gCase, gNum, gGen));
  return out.join(" · ");
}

function hebrew(code: string): string {
  const segments = code.slice(1).split("/").map((s) => {
    if (!s) return "";
    const pos = hPos[s[0]];
    if (!pos) return s;
    const suffixed = (label: string) => [label, ...(isDigit(s[2]) ? withPerson(s.slice(2), hGen, hNum) : [])];
    switch (s[0]) {
      case "V": return ["Verb", ...read(s.slice(1), hStem, hConj), ...withPerson(s.slice(3), hGen, hNum, hState)].join(" · ");
      case "T": return hParticle[s[1]] ?? "Particle";
      case "N": return [{ p: "Proper noun", g: "Gentilic noun" }[s[1]] ?? "Noun", ...read(s.slice(2), hGen, hNum, hState)].join(" · ");
      case "A": return ["Adjective", ...read(s.slice(2), hGen, hNum, hState)].join(" · ");
      case "S": return suffixed({ d: "Directional he", h: "Paragogic he", n: "Paragogic nun" }[s[1]] ?? "Pronominal suffix").join(" · ");
      case "P": return suffixed("Pronoun").join(" · ");
      default: return pos;
    }
  });
  return (code[0] === "A" ? "Aramaic " : "") + segments.filter(Boolean).join("  +  ");
}

export const describe = (code: string) => (!code.trim() ? "" : /^[HA]/.test(code) && !/^(HEB|ARAM|ADV|ADJ|A-)/.test(code) ? hebrew(code) : greek(code));
