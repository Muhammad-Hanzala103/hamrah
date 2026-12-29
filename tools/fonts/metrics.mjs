// Changes only the height a font asks for, not its letters: node metrics.mjs in.ttf out.ttf ascent descent (in em).
// Gulzar asks for 2.7 times its size, and Compose keeps that room around every single line, whatever lineHeight says.
// Its license (SIL OFL 1.1, no reserved font name) allows changed copies under the same license.
import fs from 'node:fs';
const [from, to, up, down] = process.argv.slice(2);
const font = fs.readFileSync(from);
const tables = {};
for (let i = 0; i < font.readUInt16BE(4); i++) {
  const at = 12 + 16 * i;
  tables[font.toString('latin1', at, at + 4)] = { at, start: font.readUInt32BE(at + 8), length: font.readUInt32BE(at + 12) };
}
const { head, hhea, 'OS/2': os2 } = tables;
const em = font.readUInt16BE(head.start + 18), high = Math.round(up * em), low = Math.round(down * em);
font.writeInt16BE(high, hhea.start + 4); font.writeInt16BE(-low, hhea.start + 6); font.writeInt16BE(0, hhea.start + 8);
font.writeInt16BE(high, os2.start + 68); font.writeInt16BE(-low, os2.start + 70); font.writeInt16BE(0, os2.start + 72);
font.writeUInt16BE(high, os2.start + 74); font.writeUInt16BE(low, os2.start + 76);
const sum = (start, length) => { let all = 0; for (let i = 0; i < length; i += 4) { let word = 0; for (let k = 0; k < 4; k++) word = word * 256 + (font[start + i + k] ?? 0); all = (all + word) >>> 0; } return all; };
font.writeUInt32BE(0, head.start + 8);
for (const table of [head, hhea, os2]) font.writeUInt32BE(sum(table.start, table.length), table.at + 4);
font.writeUInt32BE((0xB1B0AFBA - sum(0, font.length)) >>> 0, head.start + 8);
fs.writeFileSync(to, font);
