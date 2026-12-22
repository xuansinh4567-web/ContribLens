package com.contriblens.bench.tactic;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ScriptStyleTest {

    @Test
    void changesOnlyIndentationAndQuotesThatPrettierWouldChange() {
        String src = """
                import a from './a'; // it's a comment 'x'
                const css = "font-family: 'Inter'";
                  const s = ok ? 'yes' : 'say "hi"';
                  const t = `line
                  kept 'as is' ${ok ? 'a' : `b ${'c'}`}
                  end`;
                  const re = /['"]/g, u = 'http://x.vn';
                  return <p title='x'>Don't, it's fine</p>;
                """;
        assertEquals("""
                import a from "./a"; // it's a comment 'x'
                const css = "font-family: 'Inter'";
                    const s = ok ? "yes" : 'say "hi"';
                    const t = `line
                  kept 'as is' ${ok ? "a" : `b ${"c"}`}
                  end`;
                    const re = /['"]/g, u = "http://x.vn";
                    return <p title="x">Don't, it's fine</p>;
                """, ScriptStyle.prettier(src));
    }
}
