import test from "node:test";
import assert from "node:assert/strict";
import { buildCsv } from "./csvExport.ts";

test("buildCsv prepends UTF-8 BOM, escapes quotes/commas/newlines, and neutralizes formula cells", () => {
  const csv = buildCsv(
    ["Mã thẻ", "Khách hàng", "Ghi chú"],
    [
      ["XSM00001", 'Nguyễn "An", Bình', "Dòng 1\nDòng 2"],
      ["XSM00002", "=HYPERLINK(\"bad\")", null],
    ]
  );

  assert.ok(csv.startsWith("\uFEFF"), "Must start with UTF-8 BOM for Vietnamese Excel compatibility");
  const lines = csv.slice(1).split("\r\n");
  assert.equal(lines[0], "Mã thẻ,Khách hàng,Ghi chú");
  assert.equal(lines[1], 'XSM00001,"Nguyễn ""An"", Bình","Dòng 1\nDòng 2"');
  assert.equal(lines[2], `XSM00002,"'=HYPERLINK(""bad"")",`);
});
