package com.contriblens.spike;

import com.github.gumtreediff.actions.EditScript;
import com.github.gumtreediff.actions.SimplifiedChawatheScriptGenerator;
import com.github.gumtreediff.actions.model.Action;
import com.github.gumtreediff.gen.TreeGenerator;
import com.github.gumtreediff.gen.treesitterng.JavaScriptTreeSitterNgTreeGenerator;
import com.github.gumtreediff.gen.treesitterng.TsxTreeSitterNgTreeGenerator;
import com.github.gumtreediff.gen.treesitterng.TypeScriptTreeSitterNgTreeGenerator;
import com.github.gumtreediff.matchers.MappingStore;
import com.github.gumtreediff.matchers.Matchers;
import com.github.gumtreediff.tree.Tree;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.util.io.DisabledOutputStream;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;

/**
 * Thử kỹ thuật giai đoạn A2: tree-sitter (qua gen.treesitter-ng của GumTree) có parse được toàn bộ JS/JSX/TS
 * của một repo đồ án thật không, nhanh không, và diff có bỏ qua được đổi định dạng không.
 *
 * <pre>java ... JsSyntaxSpike &lt;repo&gt; [sha-commit-để-diff ...]</pre>
 */
public final class JsSyntaxSpike {

    public static void main(String[] args) throws Exception {
        try (Repository repo = new FileRepositoryBuilder().findGitDir(new File(args[0])).build();
             RevWalk walk = new RevWalk(repo)) {
            RevCommit head = walk.parseCommit(repo.resolve("refs/remotes/origin/HEAD") != null
                    ? repo.resolve("refs/remotes/origin/HEAD") : repo.resolve("HEAD"));

            // 1. Parse mọi file JS/TS ở HEAD.
            int files = 0, withErrors = 0, nodes = 0;
            long bytes = 0, nanos = 0, maxNanos = 0;
            String slowest = "";
            try (TreeWalk tw = new TreeWalk(repo)) {
                tw.addTree(head.getTree());
                tw.setRecursive(true);
                while (tw.next()) {
                    String path = tw.getPathString();
                    TreeGenerator gen = generator(path);
                    if (gen == null || path.contains("node_modules/")) continue;
                    String src = new String(repo.open(tw.getObjectId(0)).getBytes(), StandardCharsets.UTF_8);
                    long t0 = System.nanoTime();
                    Tree root = gen.generateFrom().string(src).getRoot();
                    long dt = System.nanoTime() - t0;
                    files++;
                    bytes += src.length();
                    nanos += dt;
                    if (dt > maxNanos) { maxNanos = dt; slowest = path; }
                    nodes += root.getMetrics().size;
                    if (hasError(root)) { withErrors++; if (withErrors <= 5) System.out.println("  lỗi cú pháp: " + path); }
                }
            }
            System.out.printf("Parse %d file JS/TS (%d KB, %d nút): %d file có nút ERROR; tổng %.2f s, chậm nhất %.0f ms (%s)%n",
                    files, bytes / 1024, nodes, withErrors, nanos / 1e9, maxNanos / 1e6, slowest);

            // 2. Diff các commit được chỉ định.
            for (int i = 1; i < args.length; i++) {
                RevCommit c = walk.parseCommit(repo.resolve(args[i]));
                RevCommit p = walk.parseCommit(c.getParent(0));
                Map<String, Integer> byType = new TreeMap<>();
                int actions = 0, changedFiles = 0;
                long t0 = System.nanoTime();
                try (DiffFormatter df = new DiffFormatter(DisabledOutputStream.INSTANCE)) {
                    df.setRepository(repo);
                    df.setDetectRenames(true);
                    for (DiffEntry e : df.scan(p.getTree(), c.getTree())) {
                        String path = e.getChangeType() == DiffEntry.ChangeType.DELETE ? e.getOldPath() : e.getNewPath();
                        TreeGenerator gen = generator(path);
                        if (gen == null) continue;
                        changedFiles++;
                        Tree a = parse(gen, repo, e.getOldId().toObjectId());
                        Tree b = parse(gen, repo, e.getNewId().toObjectId());
                        MappingStore m = Matchers.getInstance().getMatcher().match(a, b);
                        EditScript script = new SimplifiedChawatheScriptGenerator().computeActions(m);
                        for (Action act : script) {
                            actions++;
                            byType.merge(act.getName() + " " + act.getNode().getType().name, 1, Integer::sum);
                        }
                    }
                }
                System.out.printf("%nCommit %s (%s): %d file JS/TS, %d action, %.2f s%n", c.abbreviate(7).name(),
                        c.getShortMessage(), changedFiles, actions, (System.nanoTime() - t0) / 1e9);
                byType.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(15)
                        .forEach(en -> System.out.printf("  %5d  %s%n", en.getValue(), en.getKey()));
            }

            // 3. Đổi định dạng: thụt lề khác, xuống dòng khác, phải ra 0 action.
            String sample = """
                    import React, { useState } from 'react';
                    export default function Card({ title, items }) {
                      const [open, setOpen] = useState(false);
                      if (!items) return null;
                      return (<div className="card p-4" onClick={() => setOpen(!open)}>
                        <h2>{title}</h2>{open && items.map(i => <Item key={i.id} {...i} />)}</div>);
                    }
                    """;
            String reformatted = """
                    import React, {useState} from 'react'
                    export default function Card({
                        title,
                        items,
                    }) {
                        const [open, setOpen] = useState(false)
                        if (!items)
                            return null
                        return (
                            <div className="card p-4" onClick={() => setOpen(!open)}>
                                <h2>{title}</h2>
                                {open && items.map((i) => <Item key={i.id} {...i} />)}
                            </div>
                        )
                    }
                    """;
            TreeGenerator jsx = new JavaScriptTreeSitterNgTreeGenerator();
            for (String[] pair : new String[][]{{sample, reformatted}, {sample, sample.replace("'react'", "\"react\"")},
                    {sample, sample.replace("card p-4", "card p-6 shadow")}}) {
                Tree a = jsx.generateFrom().string(pair[0]).getRoot();
                Tree b = jsx.generateFrom().string(pair[1]).getRoot();
                EditScript s = new SimplifiedChawatheScriptGenerator().computeActions(Matchers.getInstance().getMatcher().match(a, b));
                System.out.println("\nThử đổi định dạng: " + s.size() + " action");
                for (Action act : s) System.out.println("  " + act.getName() + " " + act.getNode().getType() + " '" + act.getNode().getLabel() + "'");
            }
            System.out.println("\nCây mẫu:\n" + jsx.generateFrom().string(sample).getRoot().toTreeString());
        }
    }

    static TreeGenerator generator(String path) {
        String p = path.toLowerCase();
        if (p.endsWith(".js") || p.endsWith(".jsx") || p.endsWith(".mjs") || p.endsWith(".cjs")) return new JavaScriptTreeSitterNgTreeGenerator();
        if (p.endsWith(".tsx")) return new TsxTreeSitterNgTreeGenerator();
        if (p.endsWith(".ts")) return new TypeScriptTreeSitterNgTreeGenerator();
        return null;
    }

    static Tree parse(TreeGenerator gen, Repository repo, ObjectId id) throws Exception {
        String src = id.equals(ObjectId.zeroId()) ? "" : new String(repo.open(id).getBytes(), StandardCharsets.UTF_8);
        return gen.generateFrom().string(src).getRoot();
    }

    static boolean hasError(Tree t) {
        for (Tree d : t.preOrder()) if (d.getType().name.equals("ERROR") || d.getType().name.equals("MISSING")) return true;
        return false;
    }
}
