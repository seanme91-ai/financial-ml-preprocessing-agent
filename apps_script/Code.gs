/**
 * Google Apps Script Web App Bridge for the Financial ML Preprocessing Pipeline.
 *
 * Allows GitHub Actions (or local runs) to read the source Google Sheet and publish
 * formatted processed tabs to the destination Google Sheet without Google Cloud Console.
 *
 * Setup:
 *   1. Open your Destination Google Sheet -> Extensions -> Apps Script.
 *   2. Replace Code.gs contents with this script and set API_TOKEN below.
 *   3. Click Deploy -> New deployment -> Web app
 *      - Execute as: Me
 *      - Who has access: Anyone
 *   4. Authorize when prompted and copy the /exec Web App URL.
 */

const API_TOKEN = "REPLACE_WITH_YOUR_SECRET_TOKEN";
// Optional: list allowed spreadsheet IDs to restrict access (empty array allows any sheet accessible to deployer).
const ALLOWED_SHEET_IDS = [];

function checkSheetAllowed(sheetId) {
  if (!sheetId) {
    throw new Error("Missing spreadsheet ID.");
  }
  if (ALLOWED_SHEET_IDS.length > 0 && ALLOWED_SHEET_IDS.indexOf(String(sheetId)) === -1) {
    throw new Error("Spreadsheet ID not permitted.");
  }
}

function withScriptLock(fn) {
  const lock = LockService.getScriptLock();
  lock.waitLock(30000);
  try {
    return fn();
  } finally {
    lock.releaseLock();
  }
}

function normalizeDateCell(cell) {
  const rawVal = cell.getValue();
  if (rawVal instanceof Date && !isNaN(rawVal.getTime())) {
    return Utilities.formatDate(rawVal, "UTC", "yyyy-MM-dd");
  }
  const s = String(cell.getDisplayValue()).trim();
  const m = s.match(/^(\d{4})-(\d{2})-(\d{2})/);
  return m ? m[0] : s;
}

function jsonResponse(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}

function doGet() {
  return jsonResponse({ ok: true, status: "Financial ML Pipeline Apps Script bridge is active." });
}

function doPost(e) {
  try {
    if (!e || !e.postData || !e.postData.contents) {
      return jsonResponse({ ok: false, error: "Empty POST body." });
    }
    const req = JSON.parse(e.postData.contents);
    if (!API_TOKEN || API_TOKEN === "REPLACE_WITH_YOUR_SECRET_TOKEN" || req.token !== API_TOKEN) {
      return jsonResponse({ ok: false, error: "Unauthorized token." });
    }

    const action = req.action;
    if (action === "fetch") {
      return handleFetch(req);
    }
    if (action === "get_tail") {
      return handleGetTail(req);
    }
    if (action === "append_row") {
      return withScriptLock(() => handleAppendRow(req));
    }
    if (action === "prepare_tab") {
      return withScriptLock(() => handlePrepareTab(req));
    }
    if (action === "write_chunk") {
      return withScriptLock(() => handleWriteChunk(req));
    }
    if (action === "format_tab") {
      return withScriptLock(() => handleFormatTab(req));
    }
    if (action === "apply_color_scales") {
      return withScriptLock(() => handleApplyColorScales(req));
    }
    if (action === "rebuild_charts") {
      return withScriptLock(() => handleRebuildCharts(req));
    }
    return jsonResponse({ ok: false, error: "Unknown action: " + action });
  } catch (err) {
    return jsonResponse({ ok: false, error: String(err && err.message ? err.message : err) });
  }
}

function handleGetTail(req) {
  checkSheetAllowed(req.source_id);
  const ss = SpreadsheetApp.openById(req.source_id);
  const sheet = req.sheet_name ? ss.getSheetByName(req.sheet_name) : ss.getSheets()[0];
  if (!sheet) {
    return jsonResponse({ ok: false, error: "Sheet not found: " + req.sheet_name });
  }
  const lastRow = sheet.getLastRow();
  const lastCol = sheet.getLastColumn();
  if (lastRow === 0 || lastCol === 0) {
    return jsonResponse({ ok: true, headers: [], tail_rows: [], last_row: 0 });
  }
  const headers = sheet.getRange(1, 1, 1, lastCol).getDisplayValues()[0];
  const count = Math.min(Math.max(1, Number(req.tail_rows || 5)), Math.max(0, lastRow - 1));
  const tailRows = count > 0
    ? sheet.getRange(lastRow - count + 1, 1, count, lastCol).getDisplayValues()
    : [];
  return jsonResponse({ ok: true, headers: headers, tail_rows: tailRows, last_row: lastRow });
}

function handleAppendRow(req) {
  checkSheetAllowed(req.source_id);
  const ss = SpreadsheetApp.openById(req.source_id);
  const sheet = req.sheet_name ? ss.getSheetByName(req.sheet_name) : ss.getSheets()[0];
  if (!sheet) {
    return jsonResponse({ ok: false, error: "Sheet not found: " + req.sheet_name });
  }
  const row = req.row;
  if (!Array.isArray(row) || row.length === 0) {
    return jsonResponse({ ok: false, error: "Missing non-empty row array." });
  }
  const lastCol = sheet.getLastColumn();
  if (lastCol > 0 && row.length !== lastCol) {
    return jsonResponse({
      ok: false,
      error: "Row length mismatch: got " + row.length + ", expected " + lastCol
    });
  }
  const lastRow = sheet.getLastRow();
  const reqDate = req.date ? String(req.date).trim().slice(0, 10) : "";
  if (reqDate && lastRow >= 2) {
    const existingDate = normalizeDateCell(sheet.getRange(lastRow, 1));
    if (existingDate && /^\d{4}-\d{2}-\d{2}$/.test(existingDate) && existingDate >= reqDate) {
      return jsonResponse({
        ok: true,
        skipped: true,
        reason: "Latest recorded date " + existingDate + " is already >= " + reqDate + ".",
        last_row: lastRow
      });
    }
  }
  const safeRow = row.slice();
  if (safeRow.length > 0 && /^\d{4}-\d{2}-\d{2}$/.test(String(safeRow[0]).trim())) {
    safeRow[0] = "'" + String(safeRow[0]).trim();
  }
  sheet.appendRow(safeRow);
  const newLastRow = sheet.getLastRow();
  sheet.getRange(newLastRow, 1).setNumberFormat("@");
  SpreadsheetApp.flush();
  return jsonResponse({ ok: true, appended: true, last_row: newLastRow });
}

function handleFetch(req) {
  checkSheetAllowed(req.source_id);
  const ss = SpreadsheetApp.openById(req.source_id);
  const sheet = req.sheet_name ? ss.getSheetByName(req.sheet_name) : ss.getSheets()[0];
  if (!sheet) {
    return jsonResponse({ ok: false, error: "Sheet not found: " + req.sheet_name });
  }
  const lastRow = sheet.getLastRow();
  const lastCol = sheet.getLastColumn();
  if (lastRow === 0 || lastCol === 0) {
    return jsonResponse({ ok: true, rows: [], total_rows: 0 });
  }
  const startRow = Math.max(1, Number(req.start_row || 1));
  if (startRow > lastRow) {
    return jsonResponse({ ok: true, rows: [], total_rows: lastRow });
  }
  const numRows = Math.min(Number(req.num_rows || 2500), lastRow - startRow + 1);
  const rows = sheet.getRange(startRow, 1, numRows, lastCol).getDisplayValues();
  return jsonResponse({ ok: true, rows: rows, total_rows: lastRow });
}

function ensureSheetSize(sheet, reqRows, reqCols) {
  const curRows = sheet.getMaxRows();
  const curCols = sheet.getMaxColumns();
  if (reqRows > curRows) {
    sheet.insertRowsAfter(curRows, reqRows - curRows);
  }
  if (reqCols > curCols) {
    sheet.insertColumnsAfter(curCols, reqCols - curCols);
  }
}

function handlePrepareTab(req) {
  checkSheetAllowed(req.dest_id);
  const ss = SpreadsheetApp.openById(req.dest_id);
  let sheet = ss.getSheetByName(req.tab_name);
  if (!sheet && req.rename_sheet1) {
    const sheet1 = ss.getSheetByName("Sheet1");
    if (sheet1) {
      sheet1.setName(req.tab_name);
      sheet = sheet1;
    }
  }
  if (!sheet) {
    sheet = ss.insertSheet(req.tab_name);
  }
  sheet.clear();
  ensureSheetSize(sheet, Number(req.rows || 1), Number(req.cols || 1));
  SpreadsheetApp.flush();
  return jsonResponse({ ok: true });
}

function handleWriteChunk(req) {
  checkSheetAllowed(req.dest_id);
  const ss = SpreadsheetApp.openById(req.dest_id);
  const sheet = ss.getSheetByName(req.tab_name);
  if (!sheet) {
    return jsonResponse({ ok: false, error: "Destination tab not found: " + req.tab_name });
  }
  const values = req.values || [];
  if (values.length > 0 && values[0].length > 0) {
    const startRow = Number(req.start_row || 1);
    const numRows = values.length;
    let numCols = 0;
    for (let r = 0; r < numRows; r++) {
      if (Array.isArray(values[r]) && values[r].length > numCols) {
        numCols = values[r].length;
      }
    }
    const padded = values.map((r) => {
      const arr = Array.isArray(r) ? r.slice() : [r];
      while (arr.length < numCols) arr.push("");
      return arr;
    });
    ensureSheetSize(sheet, startRow + numRows - 1, numCols);
    sheet.getRange(startRow, 1, numRows, numCols).setValues(padded);
  }
  SpreadsheetApp.flush();
  return jsonResponse({ ok: true, written: values.length });
}

function handleFormatTab(req) {
  checkSheetAllowed(req.dest_id);
  const ss = SpreadsheetApp.openById(req.dest_id);
  const sheet = ss.getSheetByName(req.tab_name);
  if (!sheet) {
    return jsonResponse({ ok: false, error: "Destination tab not found: " + req.tab_name });
  }
  const maxRows = sheet.getMaxRows();
  const maxCols = sheet.getMaxColumns();
  const nCols = Math.min(maxCols, Math.max(1, Number(req.n_cols || sheet.getLastColumn() || 1)));
  sheet
    .getRange(1, 1, 1, nCols)
    .setBackground("#1F4E78")
    .setFontColor("#FFFFFF")
    .setFontWeight("bold");

  sheet.setFrozenRows(1);
  sheet.setFrozenColumns(req.freeze_col_a ? 1 : 0);

  const sectionRows = req.section_rows || [];
  for (let i = 0; i < sectionRows.length; i++) {
    const sr = Number(sectionRows[i]);
    if (sr >= 1 && sr <= maxRows) {
      sheet
        .getRange(sr, 1, 1, nCols)
        .setBackground("#1F4E78")
        .setFontColor("#FFFFFF")
        .setFontWeight("bold");
    }
  }

  const subheaderRows = req.subheader_rows || [];
  for (let i = 0; i < subheaderRows.length; i++) {
    const shr = Number(subheaderRows[i]);
    if (shr >= 1 && shr <= maxRows) {
      sheet
        .getRange(shr, 1, 1, nCols)
        .setBackground("#D9E1F2")
        .setFontColor("#000000")
        .setFontWeight("bold");
    }
  }

  SpreadsheetApp.flush();
  return jsonResponse({ ok: true });
}

function handleApplyColorScales(req) {
  checkSheetAllowed(req.dest_id);
  const ss = SpreadsheetApp.openById(req.dest_id);
  const rules = req.rules || [];
  const byTab = {};
  for (let i = 0; i < rules.length; i++) {
    const r = rules[i];
    if (!byTab[r.tab]) byTab[r.tab] = [];
    byTab[r.tab].push(r);
  }
  const tabs = Object.keys(byTab);
  for (let t = 0; t < tabs.length; t++) {
    const sheet = ss.getSheetByName(tabs[t]);
    if (!sheet) continue;
    const cfRules = [];
    const list = byTab[tabs[t]];
    for (let i = 0; i < list.length; i++) {
      const sp = list[i];
      const rng = sheet.getRange(
        sp.start_row + 1,
        sp.start_col + 1,
        sp.end_row - sp.start_row,
        sp.end_col - sp.start_col
      );
      let b = SpreadsheetApp.newConditionalFormatRule()
        .setGradientMinpointWithValue(sp.min_hex, SpreadsheetApp.InterpolationType.NUMBER, String(sp.min_val))
        .setGradientMaxpointWithValue(sp.max_hex, SpreadsheetApp.InterpolationType.NUMBER, String(sp.max_val))
        .setRanges([rng]);
      if (sp.mid_val !== null && sp.mid_val !== undefined && sp.mid_hex) {
        b = b.setGradientMidpointWithValue(sp.mid_hex, SpreadsheetApp.InterpolationType.NUMBER, String(sp.mid_val));
      }
      cfRules.push(b.build());
    }
    sheet.setConditionalFormatRules(cfRules);
  }
  SpreadsheetApp.flush();
  return jsonResponse({ ok: true, rules_applied: rules.length });
}

function handleRebuildCharts(req) {
  checkSheetAllowed(req.dest_id);
  const ss = SpreadsheetApp.openById(req.dest_id);
  const specs = req.charts || [];
  const cleared = {};
  let chartsCreated = 0;
  for (let i = 0; i < specs.length; i++) {
    const sp = specs[i];
    const target = ss.getSheetByName(sp.target_tab);
    if (!target) continue;
    if (!cleared[sp.target_tab]) {
      const existing = target.getCharts();
      for (let c = 0; c < existing.length; c++) {
        target.removeChart(existing[c]);
      }
      cleared[sp.target_tab] = true;
    }
    const domSheet = ss.getSheetByName(sp.domain.tab);
    if (!domSheet) continue;
    const typeMap = {
      LINE: Charts.ChartType.LINE,
      COLUMN: Charts.ChartType.COLUMN,
      BAR: Charts.ChartType.BAR,
      COMBO: Charts.ChartType.COMBO,
      AREA: Charts.ChartType.AREA,
      SCATTER: Charts.ChartType.SCATTER
    };
    const chartType = typeMap[sp.chart_type] || Charts.ChartType.LINE;
    ensureSheetSize(target, sp.anchor_row + 1, sp.anchor_col + 1);
    let builder = target.newChart()
      .setChartType(chartType)
      .setPosition(sp.anchor_row + 1, sp.anchor_col + 1, 8, 6)
      .setOption("title", sp.title)
      .setOption("width", sp.width || 660)
      .setOption("height", sp.height || 380)
      .setOption("legend", { position: "bottom" })
      .setNumHeaders(1);

    if (sp.x_title) builder = builder.setOption("hAxis.title", sp.x_title);
    if (sp.y_left_title) builder = builder.setOption("vAxes.0.title", sp.y_left_title);
    if (sp.y_right_title) builder = builder.setOption("vAxes.1.title", sp.y_right_title);
    if (sp.interpolate_nulls === false) builder = builder.setOption("interpolateNulls", false);

    builder = builder.addRange(
      domSheet.getRange(
        sp.domain.sr + 1,
        sp.domain.sc + 1,
        sp.domain.er - sp.domain.sr,
        sp.domain.ec - sp.domain.sc
      )
    );
    const seriesOpts = {};
    let outIdx = 0;
    for (let s = 0; s < (sp.series || []).length; s++) {
      const ser = sp.series[s];
      const sSheet = ss.getSheetByName(ser.tab);
      if (!sSheet) continue;
      builder = builder.addRange(
        sSheet.getRange(ser.sr + 1, ser.sc + 1, ser.er - ser.sr, ser.ec - ser.sc)
      );
      const opt = { color: ser.color || "#1F4E78", targetAxisIndex: ser.axis === "RIGHT_AXIS" ? 1 : 0 };
      if (sp.chart_type === "COMBO" && ser.type) {
        opt.type = ser.type === "COLUMN" ? "bars" : "line";
      }
      if (sp.chart_type === "SCATTER") {
        opt.lineWidth = ser.line_width || 1.5;
        opt.pointSize = 0;
      } else if (ser.line_width) {
        opt.lineWidth = ser.line_width;
      }
      if (ser.dashed) opt.lineDashStyle = [6, 4];
      seriesOpts[outIdx++] = opt;
    }
    builder = builder.setOption("series", seriesOpts);
    target.insertChart(builder.build());
    chartsCreated++;
  }
  SpreadsheetApp.flush();
  return jsonResponse({ ok: true, charts_created: chartsCreated });
}
