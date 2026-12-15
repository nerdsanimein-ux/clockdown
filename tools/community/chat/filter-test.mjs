// Filter check: node filter-test.mjs src/index.js  (pulls filter() out of the Worker and runs block/allow cases).
import { readFileSync } from "node:fs";
const src = readFileSync(process.argv[2], "utf8");
const start = src.indexOf("// Look-alike letters"), end = src.indexOf("const MOODS");
const filter = new Function("MAX_LEN", src.slice(start, end) + "; return filter;")(300);
const block = ["ring 9 8 7 6 5 4 3 2 1 0", "ring ９８７６５４３２１０", "98765/43210", "mail rahul (at) gmail (dot) com", "rahul@gmail.com", "go to example dot com", "exam​ple.com", "https://x.y", "follow ＠rahul_insta", "insta: rahul_k", "insta rahul_k99", "@ rahul", "you chu‍tiya", "B.S.D.K", "gаndu", "chut1ya", "chutiyaa", "चूतिया", "sluts", "kill  yourself", "x".repeat(301), "   ", "​​", "go to site.dev"];
const allow = ["the MC was great", "BC block is near", "grand idea!", "skyscraper view", "Mr Nigam is here", "who's singing next??", "2 slots left at 5 pm", "see you at the gate", "insta is down today", "class at 9:30 in room 204", "brandish that poster", "Sports week 2026 starts", "that poetry one was 🔥"];
let bad = 0;
for (const t of block) if (!filter(t)) { bad++; console.log("NOT BLOCKED:", JSON.stringify(t)); }
for (const t of allow) { const w = filter(t); if (w) { bad++; console.log("WRONGLY BLOCKED:", JSON.stringify(t), "->", w); } }
console.log(bad ? bad + " filter mistakes" : `filter OK: ${block.length} blocked, ${allow.length} allowed`);
