// Đọc kết quả của một job đỏ và nói rõ hỏng ở đâu: ghi annotation (file, dòng, lỗi) và bảng tóm tắt cho GitHub Actions.
//   node ci-report.mjs maven <maven.log> [module]    lỗi biên dịch và test sai
//   node ci-report.mjs process <process.json>        vi phạm quy ước nhóm
import { appendFileSync, existsSync, readFileSync, readdirSync } from 'node:fs';
import { join, relative } from 'node:path';

const [mode, input, module] = process.argv.slice(2);
const problems = mode === 'process' ? violations(input) : [...compileErrors(input), ...failedTests(module)];
if (!problems.length) {
  problems.push({ title: 'Job đỏ nhưng không rõ lý do', message: tail(input) });
}

for (const p of problems) {
  const at = p.file ? `file=${prop(p.file)},line=${p.line ?? 1},` : '';
  console.log(`::error ${at}title=${prop(p.title)}::${data(p.message)}`);
}
if (process.env.GITHUB_STEP_SUMMARY) {
  appendFileSync(process.env.GITHUB_STEP_SUMMARY, problems.map(p =>
    `### ${p.title}\n${p.file ? `\`${p.file}:${p.line ?? 1}\`\n` : ''}\n\`\`\`\n${p.message.replaceAll('```', "'''")}\n\`\`\`\n`).join('\n'));
}

function compileErrors(log) {
  const seen = new Map();
  for (const m of read(log).matchAll(/^\[ERROR\] (\S.*\.java):\[(\d+),\d+\] (.*)$/gm)) {
    const file = relative(process.cwd(), m[1]).replaceAll('\\', '/');
    seen.set(`${file}:${m[2]}`, { title: 'Lỗi biên dịch', file, line: m[2], message: m[3] });
  }
  return [...seen.values()];
}

function failedTests(module) {
  const dir = module && join(module, 'target', 'surefire-reports');
  if (!dir || !existsSync(dir)) return [];
  const out = [];
  for (const f of readdirSync(dir).filter(n => /^TEST-.*\.xml$/.test(n))) {
    for (const [, attrs, body] of read(join(dir, f)).matchAll(/<testcase ([^>]*[^/])>([\s\S]*?)<\/testcase>/g)) {
      const bad = body.match(/<(?:failure|error)\b[^>]*>([\s\S]*?)<\/(?:failure|error)>/);
      if (!bad) continue;
      const name = attr(attrs, 'name');
      const cls = attr(attrs, 'classname').replace(/\$.*/, '');
      const source = cls.split('.').pop() + '.java';
      const stack = decode(bad[1].replace(/^\s*<!\[CDATA\[|\]\]>\s*$/g, ''));
      out.push({
        title: `Test sai: ${cls.split('.').pop()}.${name}`,
        file: `${module}/src/test/java/${cls.replaceAll('.', '/')}.java`,
        line: stack.match(new RegExp(`\\(${source.replace('.', '\\.')}:(\\d+)\\)`))?.[1],
        message: stack.split(/\r?\n/).filter(l => !/^\s+at (?!com\.contriblens)/.test(l)).slice(0, 15).join('\n').slice(0, 2000),
      });
    }
  }
  return out;
}

function violations(file) {
  if (!existsSync(file)) return [];
  return JSON.parse(read(file)).findings.filter(f => !f.waiver && ['major', 'critical'].includes(f.severity)).map(f => {
    const where = (f.evidence.locations ?? '').match(/^(.+?):(\d+) /);
    const id = f.subject.kind === 'COMMIT' ? f.subject.id.slice(0, 7) : f.subject.id;
    return { title: `Phạm quy ước ${f.ruleId}: ${id}`, file: where?.[1], line: where?.[2],
      message: [f.message, ...Object.entries(f.evidence).map(([k, v]) => `${k}: ${v}`)].join('\n') };
  });
}

function read(file) { return existsSync(file) ? readFileSync(file, 'utf8') : ''; }
function tail(file) { return read(file).split(/\r?\n/).filter(l => l.startsWith('[ERROR]')).slice(0, 20).join('\n') || 'Xem log của bước vừa đỏ.'; }
function attr(s, name) { return decode(s.match(new RegExp(`\\b${name}="([^"]*)"`))?.[1] ?? ''); }
function decode(s) {
  return s.replace(/&#(\d+);/g, (_, n) => String.fromCodePoint(n)).replaceAll('&lt;', '<').replaceAll('&gt;', '>')
    .replaceAll('&quot;', '"').replaceAll('&apos;', "'").replaceAll('&amp;', '&');
}
function data(s) { return s.replaceAll('%', '%25').replaceAll('\r', '%0D').replaceAll('\n', '%0A'); }
function prop(s) { return data(s).replaceAll(':', '%3A').replaceAll(',', '%2C'); }
