export type CsvCell = string | number | boolean | null | undefined;

function escapeCell(raw: CsvCell): string {
  if (raw === null || raw === undefined) return "";
  let text = String(raw);
  // Neutralize spreadsheet formula injection when opened in Excel
  if (/^[=+\-@\t\r]/.test(text)) {
    text = `'${text}`;
  }
  if (/[",\r\n]/.test(text)) {
    return `"${text.replace(/"/g, '""')}"`;
  }
  return text;
}

export function buildCsv(headers: string[], rows: CsvCell[][]): string {
  const headerLine = headers.map(escapeCell).join(",");
  const bodyLines = rows.map((row) => row.map(escapeCell).join(","));
  return `\uFEFF${[headerLine, ...bodyLines].join("\r\n")}`;
}

export function downloadCsv(filename: string, headers: string[], rows: CsvCell[][]): void {
  const content = buildCsv(headers, rows);
  const blob = new Blob([content], { type: "text/csv;charset=utf-8;" });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename.endsWith(".csv") ? filename : `${filename}.csv`;
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  URL.revokeObjectURL(url);
}
