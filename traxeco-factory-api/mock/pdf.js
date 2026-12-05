/* eslint-disable */
/** Sinh file PDF hợp lệ tối giản (1 trang, font Helvetica) — không cần thư viện. */

function esc(s) {
  // PDF string: escape \ ( ) và bỏ ký tự ngoài Latin-1
  return String(s)
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/[^\x20-\x7E]/g, '?')
    .replace(/\\/g, '\\\\')
    .replace(/\(/g, '\\(')
    .replace(/\)/g, '\\)');
}

function makePdf(title, lines) {
  const maxLines = 60;
  const shown = lines.slice(0, maxLines);
  let y = 800;
  const ops = ['BT'];
  shown.forEach((line, idx) => {
    const size = idx === 0 ? 16 : 10;
    ops.push(`/F1 ${size} Tf`);
    ops.push(`1 0 0 1 50 ${y} Tm`);
    ops.push(`(${esc(line)}) Tj`);
    y -= idx === 0 ? 24 : 13;
  });
  ops.push('ET');
  // khung viền + dòng chữ MOCK
  ops.push('0.85 0.1 0.1 RG 2 w 30 30 535 782 re S');
  const content = ops.join('\n');

  const objects = [
    '<< /Type /Catalog /Pages 2 0 R >>',
    '<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
    '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 5 0 R >> >> /Contents 4 0 R >>',
    `<< /Length ${Buffer.byteLength(content, 'latin1')} >>\nstream\n${content}\nendstream`,
    '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>',
    `<< /Title (${esc(title)}) /Producer (Factory API Mock) /CreationDate (D:${new Date()
      .toISOString()
      .replace(/[-:T]/g, '')
      .slice(0, 14)}Z) >>`,
  ];

  let pdf = '%PDF-1.4\n%\xE2\xE3\xCF\xD3\n';
  const offsets = [];
  objects.forEach((obj, i) => {
    offsets.push(Buffer.byteLength(pdf, 'latin1'));
    pdf += `${i + 1} 0 obj\n${obj}\nendobj\n`;
  });
  const xref = Buffer.byteLength(pdf, 'latin1');
  pdf += `xref\n0 ${objects.length + 1}\n0000000000 65535 f \n`;
  offsets.forEach((o) => (pdf += `${String(o).padStart(10, '0')} 00000 n \n`));
  pdf += `trailer\n<< /Size ${objects.length + 1} /Root 1 0 R /Info 6 0 R >>\nstartxref\n${xref}\n%%EOF\n`;
  return Buffer.from(pdf, 'latin1');
}

module.exports = { makePdf };
