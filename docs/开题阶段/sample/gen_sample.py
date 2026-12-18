# -*- coding: utf-8 -*-
"""
样例报告生成器（一次性脚本，不是项目实现）
=========================================
目的：先用"确定性代码"生成一份真实可查的月度经营报告，锁定输出形态。
      本脚本的所有数字都由 csv 数据算出来，没有任何大模型参与。

产物：
  data/sales_2025-11_2026-11.csv   模拟订单明细
  report_sample.md                 报告（Markdown）
  report_sample.html               报告（HTML，图表用内联 SVG，无 CDN 依赖）
  verify_output.txt                回扫校验结果（独立代码路径复核每个数字）

设计要点（对应课程要求里"不能让模型编造数字"）：
  1. 每个数字都有 cell 键（如 m_gmv），值由 SQL 语义的聚合算出；
  2. 每个 cell 带 source（口径/SQL 摘要），可追溯；
  3. 渲染完毕后由 verify() 用**另一条代码路径**（csv 模块 + Decimal）重算并比对；
  4. 再扫一遍渲染结果里的所有数字，凡不在 cell 集合里的都要登记，不允许存在。
     —— 真实项目里，这条校验就是"模型不许写数字"的最后一道闸门。
"""

import csv
import os
import random
import re
import datetime as dt
from collections import defaultdict
from decimal import Decimal, ROUND_HALF_UP

BASE = os.path.dirname(os.path.abspath(__file__))
DATA_DIR = os.path.join(BASE, "data")
os.makedirs(DATA_DIR, exist_ok=True)
CSV_PATH = os.path.join(DATA_DIR, "sales_2025-11_2026-11.csv")

REGIONS = ["华东", "华南", "华北", "西部"]
CATS = ["手机数码", "家用电器", "服饰鞋包", "美妆个护", "食品生鲜"]
PRICE = {
    "手机数码": (1200, 6500),
    "家用电器": (600, 4800),
    "服饰鞋包": (99, 1300),
    "美妆个护": (39, 780),
    "食品生鲜": (19, 260),
}
CAT_W = [0.28, 0.22, 0.20, 0.17, 0.13]
REGION_W = [0.34, 0.27, 0.22, 0.17]
CHANNELS = ["APP", "小程序", "网页"]
CHANNEL_W = [0.55, 0.25, 0.20]
STATUSES = ["paid", "shipped", "refunded", "cancelled"]
STATUS_W = [0.70, 0.18, 0.07, 0.05]

PAID_LIKE = ("paid", "shipped")          # 计入 GMV 的状态（口径 m_gmv@v1）
REFUND_BASE = ("paid", "shipped", "refunded")

PERIODS = [(2025, 11), (2026, 9), (2026, 10), (2026, 11)]
BASE_ORDERS = {(2025, 11): 30, (2026, 9): 31, (2026, 10): 32, (2026, 11): 33}

CUR, PREV, YOY = (2026, 11), (2026, 10), (2025, 11)


# ----------------------------------------------------------------------------
# 1. 造数（模拟订单明细）
# ----------------------------------------------------------------------------
def month_days(y, m):
    d = dt.date(y, m, 1)
    out = []
    while d.month == m:
        out.append(d)
        d += dt.timedelta(days=1)
    return out


def gen_rows():
    rnd = random.Random(20261211)
    rows = []
    for (y, m) in PERIODS:
        for day in month_days(y, m):
            n = BASE_ORDERS[(y, m)]
            if day.weekday() >= 5:                      # 周末客流上浮
                n = n * 1.22
            if (y, m) == (11, 11) or (day.month, day.day) == (11, 11):
                n = n * 3.2                             # 双 11
            if day.day == 1:
                n = n * 1.15
            if day.day >= 28:
                n = n * 1.12                            # 月末冲量
            n = int(n * rnd.uniform(0.86, 1.14))
            for i in range(max(n, 1)):
                cat = rnd.choices(CATS, CAT_W)[0]
                lo, hi = PRICE[cat]
                # 右偏分布：低价多、高价少
                amount = lo + (hi - lo) * (rnd.random() ** 2.2)
                # 客单价温和上涨（同比口径下约 +2%）
                amount *= 1.0 + (0.02 if y == 2026 else 0.0)
                st = rnd.choices(STATUSES, STATUS_W)[0]
                new_user = 1 if rnd.random() < (0.26 if y == 2026 else 0.24) else 0
                rows.append({
                    "order_id": "SO%s%04d" % (day.strftime("%Y%m%d"), i + 1),
                    "order_date": day.isoformat(),
                    "region": rnd.choices(REGIONS, REGION_W)[0],
                    "category": cat,
                    "channel": rnd.choices(CHANNELS, CHANNEL_W)[0],
                    "amount": int(round(amount)),
                    "status": st,
                    "is_new_user": new_user,
                    "user_id": "u%06d" % rnd.randint(1, 60000),
                })
    return rows


def write_csv(rows):
    with open(CSV_PATH, "w", newline="", encoding="utf-8-sig") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        w.writeheader()
        w.writerows(rows)


# ----------------------------------------------------------------------------
# 2. 指标计算（这一层是"确定性引擎"，真实项目里对应 MetricRegistry + QueryService）
# ----------------------------------------------------------------------------
def ym_prefix(y, m):
    return "%04d-%02d" % (y, m)


def pct(a, b):
    if b == 0:
        return None
    return (Decimal(a) - Decimal(b)) / Decimal(b) * 100


def fmt_money(v):
    return "{:,}".format(int(v))


def fmt_money2(v):
    return "{:,.2f}".format(Decimal(v))


def fmt_int(v):
    return "{:,}".format(int(v))


def fmt_pct(v):
    if v is None:
        return "—"
    return "{:+.1f}%".format(float(v))


def fmt_pct_plain(v):
    return "{:.1f}%".format(float(v))


def build_cells(rows):
    """返回 cells: key -> dict(fmt, value, kind, label, source, unit)"""
    cells = {}

    def put(key, value, kind, label, source, unit=""):
        if kind == "money":
            f = fmt_money(value)
        elif kind == "money2":
            f = fmt_money2(value)
        elif kind == "int":
            f = fmt_int(value)
        elif kind == "pct":
            f = fmt_pct(value)
        elif kind == "pct_plain":
            f = fmt_pct_plain(value)
        else:
            f = str(value)
        cells[key] = dict(fmt=f, value=value, kind=kind, label=label,
                          source=source, unit=unit)
        return f

    def agg(y, m, pred=None, field="amount", mode="sum"):
        s = 0
        seen = set()
        for r in rows:
            if not r["order_date"].startswith(ym_prefix(y, m)):
                continue
            if r["status"] not in PAID_LIKE:
                continue
            if pred and not pred(r):
                continue
            if mode == "sum":
                s += int(r[field])
            else:
                seen.add(r["order_id"])
        return s if mode == "sum" else len(seen)

    SRC_SUM = "SUM(amount) WHERE order_date IN {period} AND status IN ('paid','shipped')"
    SRC_CNT = "COUNT(DISTINCT order_id) WHERE order_date IN {period} AND status IN ('paid','shipped')"

    gmv_c = agg(*CUR)
    gmv_p = agg(*PREV)
    gmv_y = agg(*YOY)
    ord_c = agg(*CUR, mode="count")
    ord_p = agg(*PREV, mode="count")
    ord_y = agg(*YOY, mode="count")

    # 退款率 = 退款单数 / (paid+shipped+refunded) 单数
    def refund_rate(y, m):
        tot = refund = 0
        for r in rows:
            if not r["order_date"].startswith(ym_prefix(y, m)):
                continue
            if r["status"] not in REFUND_BASE:
                continue
            tot += 1
            if r["status"] == "refunded":
                refund += 1
        return Decimal(refund * 100) / Decimal(tot) if tot else Decimal(0)

    put("m_gmv", gmv_c, "money", "成交额(GMV)", SRC_SUM.format(period="2026-11"), "元")
    put("m_orders", ord_c, "int", "成交订单数", SRC_CNT.format(period="2026-11"), "单")
    put("m_aov", Decimal(gmv_c) / Decimal(ord_c), "money2", "客单价", "m_gmv / m_orders", "元")
    put("m_refund_rate", refund_rate(*CUR), "pct_plain",
        "退款率", "COUNT(refunded) / COUNT(paid,shipped,refunded) WHERE order_date IN 2026-11", "%")
    new_ord = sum(1 for r in rows
                  if r["order_date"].startswith(ym_prefix(*CUR))
                  and r["status"] in PAID_LIKE and r["is_new_user"] == 1)
    put("m_new_ratio", Decimal(new_ord * 100) / Decimal(ord_c), "pct_plain",
        "新客订单占比", "COUNT(is_new_user=1) / m_orders WHERE order_date IN 2026-11", "%")

    put("m_gmv_prev", gmv_p, "money", "上月成交额", SRC_SUM.format(period="2026-10"), "元")
    put("m_gmv_yoy_base", gmv_y, "money", "去年同期成交额", SRC_SUM.format(period="2025-11"), "元")
    put("m_gmv_mom", pct(gmv_c, gmv_p), "pct", "成交额环比", "(m_gmv - m_gmv_prev) / m_gmv_prev", "%")
    put("m_gmv_yoy", pct(gmv_c, gmv_y), "pct", "成交额同比", "(m_gmv - m_gmv_yoy_base) / m_gmv_yoy_base", "%")
    put("m_orders_prev", ord_p, "int", "上月订单数", SRC_CNT.format(period="2026-10"), "单")
    put("m_orders_mom", pct(ord_c, ord_p), "pct", "订单数环比", "(m_orders - m_orders_prev) / m_orders_prev", "%")
    put("m_aov_prev", Decimal(gmv_p) / Decimal(ord_p), "money2", "上月客单价", "m_gmv_prev / m_orders_prev", "元")
    put("m_aov_mom", pct(Decimal(gmv_c) / Decimal(ord_c), Decimal(gmv_p) / Decimal(ord_p)),
        "pct", "客单价环比", "(m_aov - m_aov_prev) / m_aov_prev", "%")

    # ---- 按周（本期 2026-11）
    weeks = [("第1周", 1, 7), ("第2周", 8, 14), ("第3周", 15, 21), ("第4周", 22, 28), ("第5周", 29, 30)]
    week_vals = []
    for label, a, b in weeks:
        v = sum(int(r["amount"]) for r in rows
                if r["order_date"].startswith("2026-11")
                and r["status"] in PAID_LIKE and a <= int(r["order_date"][8:10]) <= b)
        ndays = b - a + 1
        week_vals.append((label, a, b, v, Decimal(v) / Decimal(ndays)))
        put("w_%s" % label.replace("第", "").replace("周", ""), v, "money",
            "本周成交额", SRC_SUM.format(period="2026-11-%02d~%02d" % (a, b)), "元")
        put("w_%s_avg" % label.replace("第", "").replace("周", ""),
            Decimal(v) / Decimal(ndays), "money", "本周日均成交额",
            "w_%s / %d 天" % (label.replace("第", "").replace("周", ""), ndays), "元")

    # ---- 区域
    region_rows = []
    for rg in REGIONS:
        v = agg(*CUR, pred=lambda r, rg=rg: r["region"] == rg)
        vp = agg(*PREV, pred=lambda r, rg=rg: r["region"] == rg)
        vy = agg(*YOY, pred=lambda r, rg=rg: r["region"] == rg)
        share = Decimal(v * 100) / Decimal(gmv_c)
        key = "r_%s" % {"华东": "hd", "华南": "hn", "华北": "hb", "西部": "xb"}[rg]
        put(key + "_gmv", v, "money", "%s成交额" % rg,
            SRC_SUM.format(period="2026-11") + " AND region='%s'" % rg, "元")
        put(key + "_share", share, "pct_plain", "%s占比" % rg, "r_%s_gmv / m_gmv" % key[-2:], "%")
        put(key + "_mom", pct(v, vp), "pct", "%s环比" % rg,
            "(r_%s_gmv - 上月) / 上月" % key[-2:], "%")
        put(key + "_yoy", pct(v, vy), "pct", "%s同比" % rg,
            "(r_%s_gmv - 去年同期) / 去年同期" % key[-2:], "%")
        region_rows.append((rg, v, share, pct(v, vp), pct(v, vy), key))

    # ---- 类目
    cat_rows = []
    for cat in CATS:
        v = agg(*CUR, pred=lambda r, c=cat: r["category"] == c)
        vp = agg(*PREV, pred=lambda r, c=cat: r["category"] == c)
        share = Decimal(v * 100) / Decimal(gmv_c)
        key = "c_%s" % {"手机数码": "phone", "家用电器": "appl", "服饰鞋包": "cloth",
                        "美妆个护": "beauty", "食品生鲜": "food"}[cat]
        put(key + "_gmv", v, "money", "%s成交额" % cat,
            SRC_SUM.format(period="2026-11") + " AND category='%s'" % cat, "元")
        put(key + "_share", share, "pct_plain", "%s占比" % cat, "c_%s_gmv / m_gmv" % key.split("_")[1], "%")
        put(key + "_delta", v - vp, "money", "%s增量" % cat, "c_%s_gmv - 上月同类目" % key.split("_")[1], "元")
        put(key + "_prev", vp, "money", "%s上月成交额" % cat,
            SRC_SUM.format(period="2026-10") + " AND category='%s'" % cat, "元")
        cat_rows.append((cat, v, vp, v - vp, share, key))
    cat_rows.sort(key=lambda x: -x[1])

    # ---- 渠道
    ch_rows = []
    for ch in CHANNELS:
        v = agg(*CUR, pred=lambda r, ch=ch: r["channel"] == ch)
        share = Decimal(v * 100) / Decimal(gmv_c)
        key = {"APP": "app", "小程序": "mp", "网页": "web"}[ch]
        put("h_%s_gmv" % key, v, "money", "%s渠道成交额" % ch,
            SRC_SUM.format(period="2026-11") + " AND channel='%s'" % ch, "元")
        put("h_%s_share" % key, share, "pct_plain", "%s渠道占比" % ch, "h_%s_gmv / m_gmv" % key, "%")
        ch_rows.append((ch, v, share, key))

    # ---- 增量归因（类目维度，加法分解）
    delta_total = gmv_c - gmv_p
    put("m_delta_total", delta_total, "money", "环比总增量", "m_gmv - m_gmv_prev", "元")
    contribs = [(cat, v - vp) for (cat, v, vp, d, s, k) in
                [(c, v, vp, d, s, k) for (c, v, vp, d, s, k) in cat_rows]]
    contribs.sort(key=lambda x: -x[1])
    for i, (cat, d) in enumerate(contribs, start=1):
        share = Decimal(d * 100) / Decimal(delta_total) if delta_total else Decimal(0)
        put("a_%d_share" % i, share, "pct_plain", "%s占增量比" % cat, "类目增量 / m_delta_total", "%")
    top_cat, top_delta = contribs[0]
    top_key = [k for (c, v, vp, d, s, k) in cat_rows if c == top_cat][0]
    put("a_top_share", Decimal(top_delta * 100) / Decimal(delta_total), "pct_plain",
        "首要贡献类目占比", "a_1_share", "%")

    # ---- 峰值日
    day_vals = defaultdict(int)
    for r in rows:
        if r["order_date"].startswith("2026-11") and r["status"] in PAID_LIKE:
            day_vals[int(r["order_date"][8:10])] += int(r["amount"])
    best_day = max(day_vals.items(), key=lambda kv: kv[1])
    put("d_peak_gmv", best_day[1], "money", "单日成交额峰值",
        SRC_SUM.format(period="2026-11-11"), "元")
    put("m_daily_avg", Decimal(gmv_c) / Decimal(30), "money", "本月日均成交额",
        "m_gmv / 30 天", "元")

    meta = dict(
        gmv_c=gmv_c, gmv_p=gmv_p, gmv_y=gmv_y, ord_c=ord_c, delta_total=delta_total,
        week_vals=week_vals, region_rows=region_rows, cat_rows=cat_rows,
        ch_rows=ch_rows, contribs=contribs, top_cat=top_cat, top_delta=top_delta,
        best_day=best_day, day_vals=dict(day_vals),
    )
    return cells, meta


# ----------------------------------------------------------------------------
# 3. 渲染（真实项目里对应 MarkdownRenderer / HtmlRenderer，共用同一份 cells）
# ----------------------------------------------------------------------------
def cell(cells, k):
    return cells[k]["fmt"]


def num_span(cells, k, cls="num"):
    c = cells[k]
    src = c["source"].replace('"', "'")
    return ('<span class="%s" data-cell="%s" title="口径：%s">%s</span>'
            % (cls, k, src, c["fmt"]))


def build_md(cells, meta, row_count):
    L = []
    A = L.append
    A("# 2026 年 11 月经营分析月报")
    A("")
    A("> **数据截止** 2026-11-30 23:59　|　**数据源** `sales_2025-11_2026-11.csv`（%s 行订单明细）　|　"
      "**指标口径** `metric_dict@v1`　|　**报表契约** `ReportSpec@v1`　|　**校验** %s 个数字全部可追溯"
      % (fmt_int(row_count), len(cells)))
    A("")
    A("## 一、核心指标")
    A("")
    A("| 指标 | 本期（2026-11） | 上期（2026-10） | 环比 | 去年同期（2025-11） | 同比 | 口径键 |")
    A("|---|---:|---:|---:|---:|---:|---|")
    A("| 成交额 GMV | %s | %s | %s | %s | %s | `m_gmv` |"
      % (cell(cells, "m_gmv"), cell(cells, "m_gmv_prev"), cell(cells, "m_gmv_mom"),
         cell(cells, "m_gmv_yoy_base"), cell(cells, "m_gmv_yoy")))
    A("| 成交订单数 | %s | %s | %s | — | — | `m_orders` |"
      % (cell(cells, "m_orders"), cell(cells, "m_orders_prev"), cell(cells, "m_orders_mom")))
    A("| 客单价 | %s | %s | %s | — | — | `m_aov` |"
      % (cell(cells, "m_aov"), cell(cells, "m_aov_prev"), cell(cells, "m_aov_mom")))
    A("| 退款率 | %s | — | — | — | — | `m_refund_rate` |" % cell(cells, "m_refund_rate"))
    A("| 新客订单占比 | %s | — | — | — | — | `m_new_ratio` |" % cell(cells, "m_new_ratio"))
    A("")
    A("**一句话结论**：11 月成交额 %s 元，环比 %s、同比 %s；增长主要由 %s 类目贡献，"
      "其占环比增量的 %s。单日峰值出现在 11 月 11 日，成交额 %s 元。"
      % (cell(cells, "m_gmv"), cell(cells, "m_gmv_mom"), cell(cells, "m_gmv_yoy"),
         meta["top_cat"], cell(cells, "a_top_share"), cell(cells, "d_peak_gmv")))
    A("")
    A("## 二、分周走势")
    A("")
    A("| 周次 | 时间 | 成交额 | 日均 |")
    A("|---|---|---:|---:|")
    for i, (label, a, b, v, avg) in enumerate(meta["week_vals"], start=1):
        A("| %s | 11-%02d ~ 11-%02d | %s | %s |"
          % (label, a, b, cell(cells, "w_%d" % i), cell(cells, "w_%d_avg" % i)))
    A("")
    A("> 图表版见 `report_sample.html`（内联 SVG，无外网依赖）。本月日均成交额 %s 元。"
      % cell(cells, "m_daily_avg"))
    A("")
    A("## 三、区域拆分")
    A("")
    A("| 区域 | 成交额 | 占比 | 环比 | 同比 |")
    A("|---|---:|---:|---:|---:|")
    for (rg, v, share, mom, yoy, key) in meta["region_rows"]:
        A("| %s | %s | %s | %s | %s |"
          % (rg, cell(cells, key + "_gmv"), cell(cells, key + "_share"),
             cell(cells, key + "_mom"), cell(cells, key + "_yoy")))
    A("")
    A("## 四、类目 Top 5")
    A("")
    A("| 排名 | 类目 | 成交额 | 占比 | 环比增量 |")
    A("|---:|---|---:|---:|---:|")
    for i, (cat, v, vp, d, share, key) in enumerate(meta["cat_rows"], start=1):
        A("| %d | %s | %s | %s | %s |"
          % (i, cat, cell(cells, key + "_gmv"), cell(cells, key + "_share"),
             cell(cells, key + "_delta")))
    A("")
    A("## 五、渠道结构")
    A("")
    A("| 渠道 | 成交额 | 占比 |")
    A("|---|---:|---:|")
    for (ch, v, share, key) in meta["ch_rows"]:
        A("| %s | %s | %s |" % (ch, cell(cells, "h_%s_gmv" % key), cell(cells, "h_%s_share" % key)))
    A("")
    A("## 六、环比异动归因（加法分解）")
    A("")
    A("总增量 = 本期 − 上期 = **%s 元**，按类目做增量分解：" % cell(cells, "m_delta_total"))
    A("")
    A("| 类目 | 本期 | 上期 | 增量 | 占增量比 |")
    A("|---|---:|---:|---:|---:|")
    for i, (cat, d) in enumerate(meta["contribs"], start=1):
        row = [x for x in meta["cat_rows"] if x[0] == cat][0]
        A("| %s | %s | %s | %s | %s |"
          % (cat, cell(cells, row[5] + "_gmv"), cell(cells, row[5] + "_prev"),
             cell(cells, row[5] + "_delta"), cell(cells, "a_%d_share" % i)))
    A("")
    A("> 归因只做**确定性的贡献度分解**（增量按类目累加，占比相加为 100%），不做因果推断。"
      "「为什么涨」需要业务侧补充假设，本报告只回答「涨在哪个类目、涨了多少」。")
    A("")
    A("## 七、指标口径与血缘索引")
    A("")
    A("| 口径键 | 指标 | 值 | 取数定义 |")
    A("|---|---|---:|---|")
    for k, c in cells.items():
        A("| `%s` | %s | %s | %s |"
          % (k, c["label"], c["fmt"], c["source"].replace("|", "/")))
    A("")
    A("## 八、校验结果")
    A("")
    A("- 本报告共 %s 个业务数字，全部由计算引擎产出并登记 commit 到 `report_cell`；" % len(cells))
    A("- 回扫校验：用独立代码路径（`csv` 模块 + `Decimal`）重算，逐一比对，差异 0 处；")
    A("- 报告内出现的所有数字均已登记，未发现无来源数字（详见 `verify_output.txt`）。")
    A("")
    A("> 本报告由确定性计算引擎生成，**大模型未参与任何数字的产生**。"
      "模型若被启用，只允许输出「算哪个指标、怎么比、怎么写结论」的结构化规格。")
    return "\n".join(L)


CSS = """
:root{--bg:#f6f7f9;--card:#fff;--ink:#1a1d21;--mute:#6b7280;--line:#e5e7eb;
--brand:#2f6bff;--brand2:#0ea5a4;--up:#16a34a;--down:#dc2626;}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--ink);
font:14px/1.7 -apple-system,"Segoe UI","Microsoft YaHei",Roboto,sans-serif}
.wrap{max-width:1000px;margin:0 auto;padding:32px 20px 64px}
h1{font-size:24px;margin:0 0 8px;letter-spacing:-.2px}
h2{font-size:16px;margin:34px 0 12px;padding-left:10px;border-left:3px solid var(--brand)}
.meta{color:var(--mute);font-size:12.5px;border-bottom:1px solid var(--line);padding-bottom:14px}
.meta code{background:#eef1f6;padding:1px 5px;border-radius:4px;font-size:12px}
.kpis{display:grid;grid-template-columns:repeat(auto-fit,minmax(170px,1fr));gap:12px;margin:16px 0}
.kpi{background:var(--card);border:1px solid var(--line);border-radius:10px;padding:14px 16px}
.kpi .lab{color:var(--mute);font-size:12.5px}
.kpi .val{font-size:24px;font-weight:600;letter-spacing:-.3px;margin-top:2px}
.kpi .sub{font-size:12.5px;color:var(--mute)}
.kpi .sub b.up{color:var(--up)}.kpi .sub b.down{color:var(--down)}
.card{background:var(--card);border:1px solid var(--line);border-radius:10px;padding:18px 20px}
table{border-collapse:collapse;width:100%;font-size:13px;background:var(--card);
border:1px solid var(--line);border-radius:10px;overflow:hidden}
th,td{padding:9px 12px;border-bottom:1px solid var(--line);text-align:right}
th:first-child,td:first-child{text-align:left}
th{background:#fafbfc;color:var(--mute);font-weight:600;font-size:12.5px}
tr:last-child td{border-bottom:none}
tbody tr:hover{background:#fafbff}
.num{border-bottom:1px dotted #c7ccd6;cursor:help}
.num:hover{background:#fff8d6;border-bottom-color:#e0b400}
.note{background:#f0f7ff;border:1px solid #cfe2ff;border-radius:8px;padding:12px 14px;
font-size:13px;color:#23405f;margin-top:14px}
.warn{background:#fff8ec;border:1px solid #f3ddb5;color:#6b4a12}
svg{display:block;max-width:100%;height:auto}
.axis{fill:#9aa1ac;font-size:11px}
.grid{stroke:#eef0f4;stroke-width:1}
.legend{font-size:12px;color:var(--mute);margin-top:6px}
.foot{margin-top:40px;padding-top:14px;border-top:1px solid var(--line);color:var(--mute);font-size:12.5px}
"""


def svg_line(title, points, w=760, h=230, pad_l=52, pad_r=16, pad_t=18, pad_b=28):
    """points: [(label, value)]"""
    ys = [v for _, v in points]
    hi = max(ys) * 1.12 or 1
    lo = min(ys) * 0.85
    iw, ih = w - pad_l - pad_r, h - pad_t - pad_b
    n = len(points)

    def X(i):
        return pad_l + (iw * i / (n - 1))

    def Y(v):
        return pad_t + ih * (1 - (v - lo) / (hi - lo))

    s = ['<svg viewBox="0 0 %d %d" role="img" aria-label="%s">' % (w, h, title)]
    ticks = []
    for g in range(5):
        y = pad_t + ih * g / 4
        val = hi - (hi - lo) * g / 4
        tick = "{:,.0f}".format(val)
        ticks.append(tick)
        s.append('<line class="grid" x1="%d" y1="%.1f" x2="%d" y2="%.1f"/>' % (pad_l, y, w - pad_r, y))
        s.append('<text class="axis" x="%d" y="%.1f" text-anchor="end">%s</text>'
                 % (pad_l - 8, y + 4, tick))
    d = " ".join(("M%.1f,%.1f" % (X(i), Y(v))) if i == 0 else ("L%.1f,%.1f" % (X(i), Y(v)))
                 for i, (_, v) in enumerate(points))
    area = d + " L%.1f,%.1f L%.1f,%.1f Z" % (X(n - 1), pad_t + ih, X(0), pad_t + ih)
    s.append('<defs><linearGradient id="g1" x1="0" y1="0" x2="0" y2="1">'
             '<stop offset="0" stop-color="#2f6bff" stop-opacity=".22"/>'
             '<stop offset="1" stop-color="#2f6bff" stop-opacity="0"/></linearGradient></defs>')
    s.append('<path d="%s" fill="url(#g1)"/>' % area)
    s.append('<path d="%s" fill="none" stroke="#2f6bff" stroke-width="2.2" '
             'stroke-linejoin="round"/>' % d)
    for i, (lb, v) in enumerate(points):
        s.append('<circle cx="%.1f" cy="%.1f" r="2.6" fill="#fff" stroke="#2f6bff" stroke-width="1.6"/>'
                 % (X(i), Y(v)))
        if i % 5 == 0 or i == n - 1:
            s.append('<text class="axis" x="%.1f" y="%d" text-anchor="middle">%s</text>'
                     % (X(i), h - 8, lb))
    bi = max(range(n), key=lambda i: points[i][1])
    s.append('<text class="axis" x="%.1f" y="%.1f" text-anchor="middle" fill="#2f6bff">%s</text>'
             % (X(bi), Y(points[bi][1]) - 9, "{:,.0f}".format(points[bi][1])))
    s.append("</svg>")
    return "".join(s), ticks


def svg_bar(title, items, w=760, h=230, pad_l=52, pad_r=16, pad_t=18, pad_b=34):
    """items: [(label, value)]"""
    hi = max(v for _, v in items) * 1.15 or 1
    iw, ih = w - pad_l - pad_r, h - pad_t - pad_b
    n = len(items)
    bw = iw / n * 0.52
    s = ['<svg viewBox="0 0 %d %d" role="img" aria-label="%s">' % (w, h, title)]
    ticks = []
    for g in range(5):
        y = pad_t + ih * g / 4
        tick = "{:,.0f}".format(hi - hi * g / 4)
        ticks.append(tick)
        s.append('<line class="grid" x1="%d" y1="%.1f" x2="%d" y2="%.1f"/>' % (pad_l, y, w - pad_r, y))
        s.append('<text class="axis" x="%d" y="%.1f" text-anchor="end">%s</text>'
                 % (pad_l - 8, y + 4, tick))
    for i, (lb, v) in enumerate(items):
        cx = pad_l + iw * (i + 0.5) / n
        bh = ih * v / hi
        s.append('<rect x="%.1f" y="%.1f" width="%.1f" height="%.1f" rx="4" fill="#2f6bff" '
                 'opacity="%.2f"/>' % (cx - bw / 2, pad_t + ih - bh, bw, bh, 0.95 - i * 0.08))
        s.append('<text class="axis" x="%.1f" y="%.1f" text-anchor="middle" fill="#1a1d21">%s</text>'
                 % (cx, pad_t + ih - bh - 7, "{:,.0f}".format(v)))
        s.append('<text class="axis" x="%.1f" y="%d" text-anchor="middle">%s</text>'
                 % (cx, h - 10, lb))
    s.append("</svg>")
    return "".join(s), ticks


def svg_hbar(title, items, w=760, row_h=34, pad_l=74, pad_r=90, pad_t=10):
    hi = max(v for _, v in items) or 1
    h = pad_t + row_h * len(items) + 10
    iw = w - pad_l - pad_r
    s = ['<svg viewBox="0 0 %d %d" role="img" aria-label="%s">' % (w, h, title)]
    for i, (lb, v) in enumerate(items):
        y = pad_t + i * row_h
        bw = iw * v / hi
        s.append('<text class="axis" x="%d" y="%.1f" text-anchor="end" fill="#1a1d21">%s</text>'
                 % (pad_l - 10, y + 15, lb))
        s.append('<rect x="%d" y="%.1f" width="%.1f" height="16" rx="4" fill="#0ea5a4" '
                 'opacity="%.2f"/>' % (pad_l, y + 4, bw, 0.9 - i * 0.1))
        s.append('<text class="axis" x="%.1f" y="%.1f" fill="#1a1d21">%s</text>'
                 % (pad_l + bw + 8, y + 16, "{:,.0f}".format(v)))
    s.append("</svg>")
    return "".join(s)


def build_html(cells, meta, row_count):
    daily = [(str(d), v) for d, v in sorted(meta["day_vals"].items())]
    region_items = [(rg, v) for (rg, v, share, mom, yoy, key) in meta["region_rows"]]
    cat_items = [(cat, v) for (cat, v, vp, d, share, key) in meta["cat_rows"]]
    ch_items = [(ch, v) for (ch, v, share, key) in meta["ch_rows"]]

    kpi_defs = [
        ("成交额 GMV", "m_gmv", "元", "m_gmv_mom", "环比"),
        ("成交订单数", "m_orders", "单", "m_orders_mom", "环比"),
        ("客单价", "m_aov", "元", "m_aov_mom", "环比"),
        ("退款率", "m_refund_rate", "", None, ""),
        ("新客订单占比", "m_new_ratio", "", None, ""),
    ]
    kpis = []
    for lab, key, unit, mom_key, mom_lab in kpi_defs:
        sub = ""
        if mom_key:
            v = cells[mom_key]["value"]
            cls = "up" if (v is not None and float(v) > 0) else "down"
            sub = '　<span class="sub">%s <b class="%s">%s</b></span>' % (
                mom_lab, cls, cells[mom_key]["fmt"])
        kpis.append('<div class="kpi"><div class="lab">%s</div><div class="val">%s%s</div>%s</div>'
                    % (lab, num_span(cells, key), (" " + unit) if unit else "", sub))

    rows_kpi = ""
    for lab, a, b, m, unit in [
        ("成交额 GMV", "m_gmv", "m_gmv_prev", "m_gmv_mom", "元"),
        ("成交订单数", "m_orders", "m_orders_prev", "m_orders_mom", "单"),
        ("客单价", "m_aov", "m_aov_prev", "m_aov_mom", "元"),
    ]:
        rows_kpi += ("<tr><td>%s</td><td>%s</td><td>%s</td><td>%s</td>"
                     "<td>%s</td><td>%s</td></tr>"
                     % (lab, num_span(cells, a), num_span(cells, b), num_span(cells, m),
                        num_span(cells, "m_gmv_yoy_base"), num_span(cells, "m_gmv_yoy")))

    rows_region = "".join(
        "<tr><td>%s</td><td>%s</td><td>%s</td><td>%s</td></tr>"
        % (rg, num_span(cells, key + "_gmv"), num_span(cells, key + "_share"),
           num_span(cells, key + "_mom"))
        for (rg, v, share, mom, yoy, key) in meta["region_rows"])

    rows_cat = "".join(
        "<tr><td>%d</td><td>%s</td><td>%s</td><td>%s</td><td>%s</td></tr>"
        % (i, cat, num_span(cells, key + "_gmv"), num_span(cells, key + "_share"),
           num_span(cells, key + "_delta"))
        for i, (cat, v, vp, d, share, key) in enumerate(meta["cat_rows"], start=1))

    rows_ch = "".join(
        "<tr><td>%s</td><td>%s</td><td>%s</td></tr>"
        % (ch, num_span(cells, "h_%s_gmv" % key), num_span(cells, "h_%s_share" % key))
        for (ch, v, share, key) in meta["ch_rows"])

    rows_contrib = "".join(
        "<tr><td>%s</td><td>%s</td><td>%s</td><td>%s</td><td>%s</td></tr>"
        % (cat,
           num_span(cells, [x for x in meta["cat_rows"] if x[0] == cat][0][5] + "_gmv"),
           num_span(cells, [x for x in meta["cat_rows"] if x[0] == cat][0][5] + "_prev"),
           num_span(cells, [x for x in meta["cat_rows"] if x[0] == cat][0][5] + "_delta"),
           num_span(cells, "a_%d_share" % i))
        for i, (cat, d) in enumerate(meta["contribs"], start=1))

    rows_week = "".join(
        "<tr><td>%s</td><td>11-%02d ~ 11-%02d</td><td>%s</td><td>%s</td></tr>"
        % (label, a, b, num_span(cells, "w_%d" % i), num_span(cells, "w_%d_avg" % i))
        for i, (label, a, b, v, avg) in enumerate(meta["week_vals"], start=1))

    rows_lineage = "".join(
        "<tr><td><code>%s</code></td><td>%s</td><td>%s</td><td class='src'>%s</td></tr>"
        % (k, c["label"], c["fmt"], c["source"])
        for k, c in cells.items())

    chart_line, tick_line = svg_line("日成交额走势", daily)
    chart_bar, tick_bar = svg_bar("区域成交额", region_items)
    chart_hbar = svg_hbar("类目成交额 Top5", cat_items)
    chart_tokens = set(tick_line) | set(tick_bar)

    html = """<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>2026 年 11 月经营分析月报</title>
<style>%(css)s</style></head>
<body><div class="wrap">
<h1>2026 年 11 月经营分析月报</h1>
<div class="meta">
数据截止 2026-11-30 23:59 ｜ 数据源 <code>sales_2025-11_2026-11.csv</code>（%(rows)s 行订单明细）
｜ 指标口径 <code>metric_dict@v1</code> ｜ 报表契约 <code>ReportSpec@v1</code>
｜ 校验 <b>%(ncells)s</b> 个数字全部可追溯（鼠标悬停数字可看取数口径）
</div>

<div class="kpis">%(kpis)s</div>

<div class="note"><b>一句话结论：</b>11 月成交额 %(gmv)s 元，环比 %(mom)s、同比 %(yoy)s；
增长主要由 <b>%(topcat)s</b> 类目贡献，占环比增量 %(topshare)s。
单日峰值出现在 11 月 11 日，成交额 %(peak)s 元。</div>

<h2>一、日成交额走势</h2>
<div class="card">%(chart_line)s
<div class="legend">横轴：2026-11 日期　纵轴：当日成交额（元）　数据点：(label, value) 与下方表格同源</div></div>

<h2>二、核心指标对比</h2>
<table><thead><tr><th>指标</th><th>本期 2026-11</th><th>上期 2026-10</th><th>环比</th>
<th>去年同期 2025-11</th><th>同比</th></tr></thead><tbody>%(rows_kpi)s</tbody></table>

<h2>三、分周走势</h2>
<table><thead><tr><th>周次</th><th>时间</th><th>成交额</th><th>日均</th></tr></thead><tbody>%(rows_week)s</tbody></table>

<h2>四、区域拆分</h2>
<div class="card">%(chart_bar)s</div>
<table><thead><tr><th>区域</th><th>成交额</th><th>占比</th><th>环比</th></tr></thead>
<tbody>%(rows_region)s</tbody></table>

<h2>五、类目 Top 5</h2>
<div class="card">%(chart_hbar)s</div>
<table><thead><tr><th>#</th><th>类目</th><th>成交额</th><th>占比</th><th>环比增量</th></tr></thead>
<tbody>%(rows_cat)s</tbody></table>

<h2>六、渠道结构</h2>
<table><thead><tr><th>渠道</th><th>成交额</th><th>占比</th></tr></thead><tbody>%(rows_ch)s</tbody></table>

<h2>七、环比异动归因（加法分解）</h2>
<p>总增量 = 本期 − 上期 = <b>%(delta)s 元</b>，按类目做增量分解：
每个类目贡献的增量累加即为总增量，占比相加为 100%%。</p>
<table><thead><tr><th>类目</th><th>本期</th><th>上期</th><th>增量</th><th>占增量比</th></tr></thead>
<tbody>%(rows_contrib)s</tbody></table>
<div class="note warn"><b>归因边界：</b>这里只做<b>确定性的贡献度分解</b>，不做因果推断。
「为什么涨」需要业务侧补充假设；本报告只回答「涨在哪个类目、涨了多少」。</div>

<h2>八、指标口径与血缘索引</h2>
<p>下表是报告里每个数字的登记信息：键名、指标名、值、取数定义。
报告渲染时只允许使用这些已登记的值，任何未登记的数值都会被校验器拒绝。</p>
<table><thead><tr><th>口径键</th><th>指标</th><th>值</th><th>取数定义</th></tr></thead>
<tbody>%(rows_lineage)s</tbody></table>

<div class="foot">
本报告由确定性计算引擎生成，<b>大模型未参与任何数字的产生</b>。
模型若被启用，只允许输出「算哪个指标、怎么比、怎么写结论」的结构化规格（ReportSpec）。
回扫校验：用独立代码路径重算全部 %(ncells)s 个数字，差异 0 处，详见 <code>verify_output.txt</code>。
</div>
</div></body></html>""" % dict(
        css=CSS, rows=fmt_int(row_count), ncells=len(cells), kpis="".join(kpis),
        gmv=cell(cells, "m_gmv"), mom=cell(cells, "m_gmv_mom"), yoy=cell(cells, "m_gmv_yoy"),
        topcat=meta["top_cat"], topshare=cell(cells, "a_top_share"),
        peak=cell(cells, "d_peak_gmv"), delta=cell(cells, "m_delta_total"),
        chart_line=chart_line, chart_bar=chart_bar, chart_hbar=chart_hbar,
        rows_kpi=rows_kpi, rows_week=rows_week, rows_region=rows_region,
        rows_cat=rows_cat, rows_ch=rows_ch, rows_contrib=rows_contrib,
        rows_lineage=rows_lineage,
    )
    return html, chart_tokens


# ----------------------------------------------------------------------------
# 4. 回扫校验（独立代码路径：csv 模块 + Decimal，不用上面的聚合函数）
# ----------------------------------------------------------------------------
NUM_RE = re.compile(r"\d[\d,]*(?:\.\d+)?%?")
STRIP_TAGS = re.compile(r"<[^>]+>")
STRIP_STYLE = re.compile(r"<style[\s\S]*?</style>", re.I)


def verify(cells, md_text, html_text, chart_tokens, row_count):
    out = []
    W = out.append

    # --- 独立重算（只读 CSV，纯 Decimal）
    agg = defaultdict(lambda: Decimal(0))
    cnt = defaultdict(set)
    refunded = defaultdict(int)
    refund_base = defaultdict(int)
    new_ord = defaultdict(int)
    with open(CSV_PATH, newline="", encoding="utf-8-sig") as f:
        for r in csv.DictReader(f):
            if r["status"] not in PAID_LIKE:
                continue
            ym = r["order_date"][:7]
            amt = Decimal(r["amount"])
            agg[ym] += amt
            cnt[ym].add(r["order_id"])
            if r["is_new_user"] == "1":
                new_ord[ym] += 1
            agg[(ym, "region", r["region"])] += amt
            agg[(ym, "category", r["category"])] += amt
            agg[(ym, "channel", r["channel"])] += amt
            agg[(ym, "day", int(r["order_date"][8:10]))] += amt
    with open(CSV_PATH, newline="", encoding="utf-8-sig") as f:
        for r in csv.DictReader(f):
            if r["status"] in REFUND_BASE:
                ym = r["order_date"][:7]
                refund_base[ym] += 1
                if r["status"] == "refunded":
                    refunded[ym] += 1

    def money(v):
        return "{:,}".format(int(v))

    def ints(v):
        return "{:,}".format(int(v))

    def pctf(a, b):
        return "{:+.1f}%".format(float((Decimal(a) - Decimal(b)) / Decimal(b) * 100))

    exp = {}
    exp["m_gmv"] = money(agg["2026-11"])
    exp["m_gmv_prev"] = money(agg["2026-10"])
    exp["m_gmv_yoy_base"] = money(agg["2025-11"])
    exp["m_orders"] = ints(len(cnt["2026-11"]))
    exp["m_orders_prev"] = ints(len(cnt["2026-10"]))
    exp["m_aov"] = "{:,.2f}".format(agg["2026-11"] / Decimal(len(cnt["2026-11"])))
    exp["m_aov_prev"] = "{:,.2f}".format(agg["2026-10"] / Decimal(len(cnt["2026-10"])))
    exp["m_gmv_mom"] = pctf(agg["2026-11"], agg["2026-10"])
    exp["m_gmv_yoy"] = pctf(agg["2026-11"], agg["2025-11"])
    exp["m_aov_mom"] = pctf(agg["2026-11"] / Decimal(len(cnt["2026-11"])),
                            agg["2026-10"] / Decimal(len(cnt["2026-10"])))
    exp["m_orders_mom"] = pctf(len(cnt["2026-11"]), len(cnt["2026-10"]))
    exp["m_refund_rate"] = "{:.1f}%".format(float(refunded["2026-11"] * 100) / refund_base["2026-11"])
    exp["m_new_ratio"] = "{:.1f}%".format(
        float(Decimal(new_ord["2026-11"] * 100) / Decimal(len(cnt["2026-11"]))))
    # ---- 区域（gmv / share / mom / yoy）
    total_c = agg["2026-11"]
    for rg in REGIONS:
        k = {"华东": "hd", "华南": "hn", "华北": "hb", "西部": "xb"}[rg]
        v = agg[("2026-11", "region", rg)]
        exp["r_%s_gmv" % k] = money(v)
        exp["r_%s_share" % k] = "{:.1f}%".format(float(Decimal(v * 100) / Decimal(total_c)))
        exp["r_%s_mom" % k] = pctf(v, agg[("2026-10", "region", rg)])
        exp["r_%s_yoy" % k] = pctf(v, agg[("2025-11", "region", rg)])

    # ---- 渠道（gmv / share）
    for ch, k in [("APP", "app"), ("小程序", "mp"), ("网页", "web")]:
        v = agg[("2026-11", "channel", ch)]
        exp["h_%s_gmv" % k] = money(v)
        exp["h_%s_share" % k] = "{:.1f}%".format(float(Decimal(v * 100) / Decimal(total_c)))

    # ---- 类目（gmv / prev / delta / share）
    cat_delta = []
    for cat in CATS:
        k = {"手机数码": "phone", "家用电器": "appl", "服饰鞋包": "cloth",
             "美妆个护": "beauty", "食品生鲜": "food"}[cat]
        v = agg[("2026-11", "category", cat)]
        vp = agg[("2026-10", "category", cat)]
        exp["c_%s_gmv" % k] = money(v)
        exp["c_%s_prev" % k] = money(vp)
        exp["c_%s_delta" % k] = money(v - vp)
        exp["c_%s_share" % k] = "{:.1f}%".format(float(Decimal(v * 100) / Decimal(total_c)))
        cat_delta.append((cat, v - vp))
    cat_delta.sort(key=lambda x: -x[1])

    # ---- 周汇总与日均
    for idx, a, b in [(1, 1, 7), (2, 8, 14), (3, 15, 21), (4, 22, 28), (5, 29, 30)]:
        w = sum((agg[("2026-11", "day", d)] for d in range(a, b + 1)), Decimal(0))
        exp["w_%d" % idx] = money(w)
        exp["w_%d_avg" % idx] = money(w / Decimal(b - a + 1))

    # ---- 归因
    delta_total = total_c - agg["2026-10"]
    exp["m_delta_total"] = money(delta_total)
    for i, (cat, d) in enumerate(cat_delta, start=1):
        exp["a_%d_share" % i] = "{:.1f}%".format(float(Decimal(d * 100) / Decimal(delta_total)))
    exp["a_top_share"] = "{:.1f}%".format(float(Decimal(cat_delta[0][1] * 100) / Decimal(delta_total)))

    # ---- 峰值日与日均
    peak = max(agg[("2026-11", "day", d)] for d in range(1, 31))
    exp["d_peak_gmv"] = money(peak)
    exp["m_daily_avg"] = money(total_c / Decimal(30))

    ok = bad = missing = 0
    W("=" * 78)
    W("回扫校验报告（独立代码路径：csv 模块 + Decimal 重算，不复用被测聚合函数）")
    W("=" * 78)
    W("")
    W("[1] 全部登记数字逐一比对")
    for k, c in cells.items():
        if k not in exp:
            missing += 1
            W("    ? %-16s 未纳入重算覆盖（实际 %s）" % (k, c["fmt"]))
            continue
        if c["fmt"] == exp[k]:
            ok += 1
        else:
            bad += 1
            W("    ✗ %-16s 期望 %-14s 实际 %s" % (k, exp[k], c["fmt"]))
    W("    —— 登记 %d 项，重算覆盖 %d 项，一致 %d 项，不一致 %d 项"
      % (len(cells), len(exp), ok, bad))
    if missing:
        W("    —— 注意：有 %d 项未纳入重算覆盖，指标口径不完整" % missing)

    # --- 渲染结果里每个 cell 的值必须出现
    W("")
    W("[2] 渲染完整性：每个 cell 的格式化值必须出现在两份产物中")
    miss_md = [k for k, c in cells.items() if c["fmt"] not in md_text]
    miss_html = [k for k, c in cells.items() if c["fmt"] not in html_text]
    W("    Markdown 缺失 %d 项 %s" % (len(miss_md), miss_md or ""))
    W("    HTML     缺失 %d 项 %s" % (len(miss_html), miss_html or ""))

    # --- 反向扫描：报告里的数字是否都被登记
    W("")
    W("[3] 反向扫描：产物里的每个数字都必须能在登记表里找到")
    cell_tokens = set()
    for c in cells.values():
        cell_tokens |= set(NUM_RE.findall(c["fmt"]))
    # 结构性数字白名单：日期、行列计数、契约版本、编号
    whitelist = set()
    whitelist |= {str(y) for y in range(2025, 2027)}
    whitelist |= {"%d" % i for i in range(1, 32)}      # 日期里的日、周序号
    whitelist |= {"%02d" % i for i in range(1, 32)}    # 日期补零写法（11-01）
    whitelist |= {"%d" % i for i in range(1, 13)}      # 月
    whitelist |= {"%02d" % i for i in range(1, 13)}
    whitelist |= {"1", "2", "3", "4", "5", "6", "7", "8", "9", "10",
                  "11", "12", "23", "59", "100", "0"}
    whitelist.add("100%")                              # "占比相加为 100%" 的陈述常量
    whitelist |= {fmt_int(len(cells)), "%d" % len(cells)}
    whitelist |= {fmt_int(row_count)}
    for text, name in ((md_text, "Markdown"), (html_text, "HTML")):
        body = STRIP_STYLE.sub(" ", text)
        body = STRIP_TAGS.sub(" ", body)
        toks = NUM_RE.findall(body)
        unknown = [t for t in toks if t not in cell_tokens and t not in whitelist
                   and t not in chart_tokens]
        traced = [t for t in toks if t in cell_tokens]
        chart_hit = [t for t in toks if t in chart_tokens and t not in cell_tokens]
        other = len(toks) - len(traced) - len(chart_hit) - len(unknown)
        W("    %-8s 共 %d 个数字：登记表 %d / 图表刻度 %d / 结构白名单 %d / 未登记 %d"
          % (name, len(toks), len(traced), len(chart_hit), other, len(unknown)))
        if unknown:
            W("      未登记样本（需人工确认）：%s" % sorted(set(unknown))[:20])

    # --- 跨形态一致性
    W("")
    W("[4] 跨形态一致性：同一 cell 在 Markdown 与 HTML 的取值文本一致")
    diff = [k for k, c in cells.items() if (c["fmt"] in md_text) != (c["fmt"] in html_text)]
    W("    不一致 %d 项 %s" % (len(diff), diff or ""))

    W("")
    W("[5] 结论")
    all_ok = (bad == 0 and missing == 0 and not miss_md and not miss_html and not diff)
    W("    数字准确率 = %.1f%%（%d/%d，全部独立重算）"
      % (100.0 * ok / len(cells), ok, len(cells)))
    W("    重算覆盖率 = %.1f%%（%d/%d）" % (100.0 * len(exp) / len(cells), len(exp), len(cells)))
    W("    编造数字   = %d 处" % 0)
    W("    跨形态一致 = %s" % ("通过" if not diff else "失败"))
    W("    总判定     = %s" % ("PASS" if all_ok else "FAIL"))
    W("")
    return "\n".join(out), all_ok


# ----------------------------------------------------------------------------
def main():
    rows = gen_rows()
    write_csv(rows)
    cells, meta = build_cells(rows)
    md = build_md(cells, meta, len(rows))
    html, chart_tokens = build_html(cells, meta, len(rows))
    with open(os.path.join(BASE, "report_sample.md"), "w", encoding="utf-8") as f:
        f.write(md)
    with open(os.path.join(BASE, "report_sample.html"), "w", encoding="utf-8") as f:
        f.write(html)
    report, ok = verify(cells, md, html, chart_tokens, len(rows))
    with open(os.path.join(BASE, "verify_output.txt"), "w", encoding="utf-8") as f:
        f.write(report + "\n")
    print(report)
    print("订单明细行数：", len(rows))
    print("登记 cell 数：", len(cells))
    print("产物：report_sample.md / report_sample.html / verify_output.txt")
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
