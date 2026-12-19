package com.contriblens.core.ast;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScriptDifferTest {

    private final ScriptDiffer differ = new ScriptDiffer();

    private static final String CARD = """
            import React, { useState } from 'react'
            import { api } from '../api'

            export default function Card({ title, items }) {
              const [open, setOpen] = useState(false)
              if (!items) return null
              const load = async id => { const r = await api.get('/items/' + id); setOpen(r.ok) }
              return (
                <div className="card p-4" onClick={() => setOpen(!open)}>
                  <h2 className='title'>{title}</h2>
                  {open && items.map(i => <Item key={i.id} item={i} onLoad={load} />)}
                </div>
              )
            }
            """;

    /** Cùng nội dung sau khi chạy Prettier: dấu chấm phẩy, dấu nháy kép, ngoặc tham số, xuống dòng. */
    private static final String CARD_PRETTIER = """
            import React, { useState } from "react";
            import { api } from "../api";

            export default function Card({ title, items }) {
              const [open, setOpen] = useState(false);
              if (!items) return null;
              const load = async (id) => {
                const r = await api.get("/items/" + id);
                setOpen(r.ok);
              };
              return (
                <div
                  className="card p-4"
                  onClick={() => setOpen(!open)}
                >
                  <h2 className="title">{title}</h2>
                  {open &&
                    items.map((i) => (
                      <Item key={i.id} item={i} onLoad={load} />
                    ))}
                </div>
              );
            }
            """;

    private FileDiff js(String before, String after) {
        return differ.diff(SyntaxLanguage.JAVASCRIPT, before, after, false);
    }

    @Test
    void prettierReformatIsNotAChange() {
        FileDiff d = js(CARD, CARD_PRETTIER);
        assertFalse(d.parseFailed());
        assertEquals(0, d.units().size(), d.units().toString());
    }

    @Test
    void classNameChangeIsStyleOnly() {
        FileDiff d = js(CARD, CARD.replace("card p-4", "card p-6 rounded-xl shadow"));
        assertEquals(1, d.units().size(), d.units().toString());
        assertEquals(UnitKind.STYLE, d.units().get(0).kind());
        assertEquals("Card", d.units().get(0).owner());
    }

    @Test
    void newBranchInAFunctionIsLogic() {
        String after = CARD.replace("  if (!items) return null\n",
                "  if (!items) return null\n  if (items.length === 0) { setOpen(false); return <Empty /> }\n");
        FileDiff d = js(CARD, after);
        assertTrue(d.count(UnitKind.LOGIC) >= 3, d.units().toString()); // if, gọi hàm, return
        assertEquals(1, d.count(UnitKind.MARKUP), d.units().toString()); // <Empty />
    }

    @Test
    void changedOperatorIsAChange() {
        FileDiff d = js(CARD, CARD.replace("'/items/' + id", "'/items/' - id"));
        assertEquals(1, d.count(UnitKind.LOGIC), d.units().toString());
        assertEquals("Card.load", d.units().get(0).owner());
    }

    @Test
    void newJsxElementIsMarkupAndItsClassIsStyle() {
        FileDiff d = js(CARD, CARD.replace("<h2 className='title'>{title}</h2>",
                "<h2 className='title'>{title}</h2>\n      <p className='muted'>Tổng {items.length}</p>"));
        assertEquals(1, d.count(UnitKind.MARKUP), d.units().toString());
        assertEquals(1, d.count(UnitKind.STYLE), d.units().toString());
        assertEquals(0, d.count(UnitKind.LOGIC), d.units().toString());
    }

    @Test
    void importIsNotScoredAsCode() {
        FileDiff d = js(CARD, "import clsx from 'clsx'\n" + CARD);
        assertEquals(1, d.units().size());
        assertEquals(UnitKind.IMPORT, d.units().get(0).kind());
    }

    @Test
    void constantsInAModuleLevelObjectAreData() {
        String before = "export const messages = {\n  vi: { home: 'Trang chủ' },\n  en: { home: 'Home' },\n}\n";
        String after = "export const messages = {\n  vi: { home: 'Trang chủ', booking: 'Đặt sân', logout: 'Đăng xuất' },\n"
                + "  en: { home: 'Home', booking: 'Booking', logout: 'Log out' },\n}\n";
        FileDiff d = js(before, after);
        assertEquals(4, d.count(UnitKind.DATA), d.units().toString());
        assertEquals(0, d.count(UnitKind.LOGIC) + d.count(UnitKind.STRUCTURE), d.units().toString());
    }

    @Test
    void functionsInAModuleLevelObjectAreStructure() {
        String before = "export const userApi = {\n  list: () => api.get('/users'),\n}\n";
        String after = "export const userApi = {\n  list: () => api.get('/users'),\n  remove: id => api.delete(`/users/${id}`),\n}\n";
        FileDiff d = js(before, after);
        assertEquals(1, d.count(UnitKind.STRUCTURE), d.units().toString());
        assertEquals(0, d.count(UnitKind.DATA), d.units().toString());
    }

    @Test
    void singleArrowParameterWithOrWithoutParenthesesIsTheSame() {
        assertEquals(0, js("const f = x => x * 2\n", "const f = (x) => x * 2;\n").units().size());
    }

    @Test
    void jsDocCountsAsDocumentation() {
        String before = "/** Tính tổng. */\nexport function sum(a, b) { return a + b }\n";
        String after = "/**\n * Tính tổng hai số nguyên.\n */\nexport function sum(a, b) { return a + b }\n";
        FileDiff d = js(before, after);
        assertEquals(1, d.units().size(), d.units().toString());
        assertEquals(UnitKind.JAVADOC, d.units().get(0).kind());
        assertEquals(0, js(before, "/**\n * Tính tổng.\n */\nexport function sum(a, b) { return a + b }\n").units().size());
    }

    @Test
    void textAfterAnEmojiKeepsCorrectOffsets() {
        String before = "const a = '🎉 xin chào'\nconst b = 'một'\n";
        String after = "const a = '🎉 xin chào'\nconst b = 'hai'\n";
        FileDiff d = js(before, after);
        assertEquals(1, d.units().size(), d.units().toString());
    }

    @Test
    void brokenSyntaxFallsBackToLineCounting() {
        assertTrue(js("const a = 1\n", "const a = (\n").parseFailed());
    }

    @Test
    void typeScriptInterfaceMembersAreStructure() {
        String before = "export interface Court { id: number; name: string }\n";
        String after = "export interface Court {\n  id: number\n  name: string\n  pricePerHour: number\n}\n";
        FileDiff d = differ.diff(SyntaxLanguage.TYPESCRIPT, before, after, false);
        assertEquals(1, d.units().size(), d.units().toString());
        assertEquals(UnitKind.STRUCTURE, d.units().get(0).kind());
    }

    @Test
    void tsxComponentParses() {
        String src = "export const Badge = ({ n }: { n: number }) => <span className=\"badge\">{n}</span>\n";
        FileDiff d = differ.diff(SyntaxLanguage.TSX, src, src.replace("badge\"", "badge badge-lg\""), false);
        assertFalse(d.parseFailed());
        assertEquals(1, d.count(UnitKind.STYLE), d.units().toString());
    }

    @Test
    void cssDeclarationsAreStyleAndReformatIsFree() {
        String before = ".card{padding:8px;color:#333}\n";
        String reformatted = ".card {\n  padding: 8px;\n  color: #333;\n}\n";
        assertEquals(0, differ.diff(SyntaxLanguage.CSS, before, reformatted, false).units().size());
        FileDiff d = differ.diff(SyntaxLanguage.CSS, before, ".card{padding:12px;color:#333;border-radius:8px}\n", false);
        assertEquals(2, d.count(UnitKind.STYLE), d.units().toString());
        assertEquals(d.units().size(), d.count(UnitKind.STYLE));
    }

    @Test
    void newNamedFunctionIsReportedForMoveAndCopyDetection() {
        String before = "export function a() { return 1 }\n";
        String after = before + "export const total = (items) => {\n  let s = 0\n  for (const it of items) s += it.price\n  return s\n}\n";
        FileDiff d = js(before, after);
        assertEquals(1, d.addedMethods().size());
        assertEquals("total", d.addedMethods().get(0).owner());
        assertTrue(d.addedMethods().get(0).statements() >= 3);
    }

    @Test
    void functionHashIgnoresNameFormattingAndLocalNames() throws Exception {
        long a = hashOfFirstFunction("function sum(items) { let s = 0; for (const it of items) s += it.price; return s }");
        long b = hashOfFirstFunction("function total(list) {\n  let acc = 0;\n  for (const x of list) acc += x.price;\n  return acc;\n}");
        long c = hashOfFirstFunction("function total(list) { let acc = 0; for (const x of list) acc += x.cost; return acc }");
        assertEquals(a, b);
        assertNotEquals(a, c);
    }

    @Test
    void bareAmpersandInJsxIsAccepted() {
        String before = """
                export const A = () => <a href="/x?q=1&w=2"><span>Sân 2 & 3</span>{ok && <b/>}</a>
                """;
        FileDiff d = js(before, before.replace("Sân 2 & 3", "Sân 2 & 4"));
        assertFalse(d.parseFailed());
        assertEquals(1, d.units().size(), d.units().toString());
        assertEquals(UnitKind.MARKUP, d.units().get(0).kind());
    }

    private static final String HANDLER = """
              const handle%1$d = async (id) => {
                const res = await api.post('/bookings/%1$d', { id, step: %1$d })
                if (!res.ok) { setError(res.message); return }
                setRows(rows.filter(r => r.id !== id))
              }
            """;

    private static final String ROW = """
                    <tr key="r%1$d" className="row"><td className="cell">{rows[%1$d].name}</td><td><button onClick={() => handle%1$d(rows[%1$d].id)}>Hủy</button></td></tr>
            """;

    @Test
    void foldingUnchangedCodeGivesTheSameUnitsAsTheFullTree() {
        StringBuilder b = new StringBuilder("import React, { useState } from 'react'\n\nexport default function Bookings({ rows }) {\n");
        for (int i = 0; i < 40; i++) {
            b.append(HANDLER.formatted(i));
        }
        b.append("  return (\n    <table className=\"table\">\n      <tbody>\n");
        for (int i = 0; i < 40; i++) {
            b.append(ROW.formatted(i));
        }
        b.append("      </tbody>\n    </table>\n  )\n}\n");
        String before = b.toString();
        String after = before
                .replace("<tr key=\"r12\" className=\"row\">", "<tr key=\"r12\" className=\"row row-active\">")
                .replace(HANDLER.formatted(17), HANDLER.formatted(17).replace("    setRows", "    toast.success('Đã hủy')\n    setRows"))
                .replace(HANDLER.formatted(30), "")
                .replace("      </tbody>\n", "      </tbody>\n      <tfoot><tr><td colSpan={2}>Tổng {rows.length}</td></tr></tfoot>\n");
        FileDiff folded = differ.diff(SyntaxLanguage.JAVASCRIPT, before, after, false, true);
        FileDiff full = differ.diff(SyntaxLanguage.JAVASCRIPT, before, after, false, false);
        assertFalse(folded.parseFailed());
        assertEquals(full.counts(), folded.counts());
        assertEquals(List.of("Bookings.handle30"), full.removedMethods().stream().map(MethodBody::owner).toList());
        assertEquals(List.of("Bookings.handle30"), folded.removedMethods().stream().map(MethodBody::owner).toList());
        assertEquals(1, folded.count(UnitKind.STYLE), folded.units().toString());
    }

    private static long hashOfFirstFunction(String src) throws Exception {
        var root = ScriptDiffer.parse(SyntaxLanguage.JAVASCRIPT, src);
        for (var t : root.preOrder()) {
            if (t.getType().name.equals("function_declaration")) {
                return ScriptDiffer.hash(t);
            }
        }
        throw new AssertionError("không thấy hàm");
    }
}
