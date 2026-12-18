# 2026 年 11 月经营分析月报

> **数据截止** 2026-11-30 23:59　|　**数据源** `sales_2025-11_2026-11.csv`（4,216 行订单明细）　|　**指标口径** `metric_dict@v1`　|　**报表契约** `ReportSpec@v1`　|　**校验** 74 个数字全部可追溯

## 一、核心指标

| 指标 | 本期（2026-11） | 上期（2026-10） | 环比 | 去年同期（2025-11） | 同比 | 口径键 |
|---|---:|---:|---:|---:|---:|---|
| 成交额 GMV | 1,486,980 | 1,182,046 | +25.8% | 1,217,331 | +22.2% | `m_gmv` |
| 成交订单数 | 1,005 | 951 | +5.7% | — | — | `m_orders` |
| 客单价 | 1,479.58 | 1,242.95 | +19.0% | — | — | `m_aov` |
| 退款率 | 8.1% | — | — | — | — | `m_refund_rate` |
| 新客订单占比 | 24.0% | — | — | — | — | `m_new_ratio` |

**一句话结论**：11 月成交额 1,486,980 元，环比 +25.8%、同比 +22.2%；增长主要由 手机数码 类目贡献，其占环比增量的 72.9%。单日峰值出现在 11 月 11 日，成交额 142,084 元。

## 二、分周走势

| 周次 | 时间 | 成交额 | 日均 |
|---|---|---:|---:|
| 第1周 | 11-01 ~ 11-07 | 298,535 | 42,647 |
| 第2周 | 11-08 ~ 11-14 | 385,077 | 55,011 |
| 第3周 | 11-15 ~ 11-21 | 345,934 | 49,419 |
| 第4周 | 11-22 ~ 11-28 | 355,382 | 50,768 |
| 第5周 | 11-29 ~ 11-30 | 102,052 | 51,026 |

> 图表版见 `report_sample.html`（内联 SVG，无外网依赖）。本月日均成交额 49,566 元。

## 三、区域拆分

| 区域 | 成交额 | 占比 | 环比 | 同比 |
|---|---:|---:|---:|---:|
| 华东 | 508,289 | 34.2% | +14.2% | +28.1% |
| 华南 | 434,695 | 29.2% | +63.7% | +47.1% |
| 华北 | 293,181 | 19.7% | +5.5% | -3.5% |
| 西部 | 250,815 | 16.9% | +29.5% | +13.3% |

## 四、类目 Top 5

| 排名 | 类目 | 成交额 | 占比 | 环比增量 |
|---:|---|---:|---:|---:|
| 1 | 手机数码 | 880,160 | 59.2% | 222,202 |
| 2 | 家用电器 | 455,025 | 30.6% | 84,859 |
| 3 | 服饰鞋包 | 95,758 | 6.4% | 2,957 |
| 4 | 美妆个护 | 44,243 | 3.0% | -2,468 |
| 5 | 食品生鲜 | 11,794 | 0.8% | -2,616 |

## 五、渠道结构

| 渠道 | 成交额 | 占比 |
|---|---:|---:|
| APP | 822,827 | 55.3% |
| 小程序 | 347,772 | 23.4% |
| 网页 | 316,381 | 21.3% |

## 六、环比异动归因（加法分解）

总增量 = 本期 − 上期 = **304,934 元**，按类目做增量分解：

| 类目 | 本期 | 上期 | 增量 | 占增量比 |
|---|---:|---:|---:|---:|
| 手机数码 | 880,160 | 657,958 | 222,202 | 72.9% |
| 家用电器 | 455,025 | 370,166 | 84,859 | 27.8% |
| 服饰鞋包 | 95,758 | 92,801 | 2,957 | 1.0% |
| 美妆个护 | 44,243 | 46,711 | -2,468 | -0.8% |
| 食品生鲜 | 11,794 | 14,410 | -2,616 | -0.9% |

> 归因只做**确定性的贡献度分解**（增量按类目累加，占比相加为 100%），不做因果推断。「为什么涨」需要业务侧补充假设，本报告只回答「涨在哪个类目、涨了多少」。

## 七、指标口径与血缘索引

| 口径键 | 指标 | 值 | 取数定义 |
|---|---|---:|---|
| `m_gmv` | 成交额(GMV) | 1,486,980 | SUM(amount) WHERE order_date IN 2026-11 AND status IN ('paid','shipped') |
| `m_orders` | 成交订单数 | 1,005 | COUNT(DISTINCT order_id) WHERE order_date IN 2026-11 AND status IN ('paid','shipped') |
| `m_aov` | 客单价 | 1,479.58 | m_gmv / m_orders |
| `m_refund_rate` | 退款率 | 8.1% | COUNT(refunded) / COUNT(paid,shipped,refunded) WHERE order_date IN 2026-11 |
| `m_new_ratio` | 新客订单占比 | 24.0% | COUNT(is_new_user=1) / m_orders WHERE order_date IN 2026-11 |
| `m_gmv_prev` | 上月成交额 | 1,182,046 | SUM(amount) WHERE order_date IN 2026-10 AND status IN ('paid','shipped') |
| `m_gmv_yoy_base` | 去年同期成交额 | 1,217,331 | SUM(amount) WHERE order_date IN 2025-11 AND status IN ('paid','shipped') |
| `m_gmv_mom` | 成交额环比 | +25.8% | (m_gmv - m_gmv_prev) / m_gmv_prev |
| `m_gmv_yoy` | 成交额同比 | +22.2% | (m_gmv - m_gmv_yoy_base) / m_gmv_yoy_base |
| `m_orders_prev` | 上月订单数 | 951 | COUNT(DISTINCT order_id) WHERE order_date IN 2026-10 AND status IN ('paid','shipped') |
| `m_orders_mom` | 订单数环比 | +5.7% | (m_orders - m_orders_prev) / m_orders_prev |
| `m_aov_prev` | 上月客单价 | 1,242.95 | m_gmv_prev / m_orders_prev |
| `m_aov_mom` | 客单价环比 | +19.0% | (m_aov - m_aov_prev) / m_aov_prev |
| `w_1` | 本周成交额 | 298,535 | SUM(amount) WHERE order_date IN 2026-11-01~07 AND status IN ('paid','shipped') |
| `w_1_avg` | 本周日均成交额 | 42,647 | w_1 / 7 天 |
| `w_2` | 本周成交额 | 385,077 | SUM(amount) WHERE order_date IN 2026-11-08~14 AND status IN ('paid','shipped') |
| `w_2_avg` | 本周日均成交额 | 55,011 | w_2 / 7 天 |
| `w_3` | 本周成交额 | 345,934 | SUM(amount) WHERE order_date IN 2026-11-15~21 AND status IN ('paid','shipped') |
| `w_3_avg` | 本周日均成交额 | 49,419 | w_3 / 7 天 |
| `w_4` | 本周成交额 | 355,382 | SUM(amount) WHERE order_date IN 2026-11-22~28 AND status IN ('paid','shipped') |
| `w_4_avg` | 本周日均成交额 | 50,768 | w_4 / 7 天 |
| `w_5` | 本周成交额 | 102,052 | SUM(amount) WHERE order_date IN 2026-11-29~30 AND status IN ('paid','shipped') |
| `w_5_avg` | 本周日均成交额 | 51,026 | w_5 / 2 天 |
| `r_hd_gmv` | 华东成交额 | 508,289 | SUM(amount) WHERE order_date IN 2026-11 AND status IN ('paid','shipped') AND region='华东' |
| `r_hd_share` | 华东占比 | 34.2% | r_hd_gmv / m_gmv |
| `r_hd_mom` | 华东环比 | +14.2% | (r_hd_gmv - 上月) / 上月 |
| `r_hd_yoy` | 华东同比 | +28.1% | (r_hd_gmv - 去年同期) / 去年同期 |
| `r_hn_gmv` | 华南成交额 | 434,695 | SUM(amount) WHERE order_date IN 2026-11 AND status IN ('paid','shipped') AND region='华南' |
| `r_hn_share` | 华南占比 | 29.2% | r_hn_gmv / m_gmv |
| `r_hn_mom` | 华南环比 | +63.7% | (r_hn_gmv - 上月) / 上月 |
| `r_hn_yoy` | 华南同比 | +47.1% | (r_hn_gmv - 去年同期) / 去年同期 |
| `r_hb_gmv` | 华北成交额 | 293,181 | SUM(amount) WHERE order_date IN 2026-11 AND status IN ('paid','shipped') AND region='华北' |
| `r_hb_share` | 华北占比 | 19.7% | r_hb_gmv / m_gmv |
| `r_hb_mom` | 华北环比 | +5.5% | (r_hb_gmv - 上月) / 上月 |
| `r_hb_yoy` | 华北同比 | -3.5% | (r_hb_gmv - 去年同期) / 去年同期 |
| `r_xb_gmv` | 西部成交额 | 250,815 | SUM(amount) WHERE order_date IN 2026-11 AND status IN ('paid','shipped') AND region='西部' |
| `r_xb_share` | 西部占比 | 16.9% | r_xb_gmv / m_gmv |
| `r_xb_mom` | 西部环比 | +29.5% | (r_xb_gmv - 上月) / 上月 |
| `r_xb_yoy` | 西部同比 | +13.3% | (r_xb_gmv - 去年同期) / 去年同期 |
| `c_phone_gmv` | 手机数码成交额 | 880,160 | SUM(amount) WHERE order_date IN 2026-11 AND status IN ('paid','shipped') AND category='手机数码' |
| `c_phone_share` | 手机数码占比 | 59.2% | c_phone_gmv / m_gmv |
| `c_phone_delta` | 手机数码增量 | 222,202 | c_phone_gmv - 上月同类目 |
| `c_phone_prev` | 手机数码上月成交额 | 657,958 | SUM(amount) WHERE order_date IN 2026-10 AND status IN ('paid','shipped') AND category='手机数码' |
| `c_appl_gmv` | 家用电器成交额 | 455,025 | SUM(amount) WHERE order_date IN 2026-11 AND status IN ('paid','shipped') AND category='家用电器' |
| `c_appl_share` | 家用电器占比 | 30.6% | c_appl_gmv / m_gmv |
| `c_appl_delta` | 家用电器增量 | 84,859 | c_appl_gmv - 上月同类目 |
| `c_appl_prev` | 家用电器上月成交额 | 370,166 | SUM(amount) WHERE order_date IN 2026-10 AND status IN ('paid','shipped') AND category='家用电器' |
| `c_cloth_gmv` | 服饰鞋包成交额 | 95,758 | SUM(amount) WHERE order_date IN 2026-11 AND status IN ('paid','shipped') AND category='服饰鞋包' |
| `c_cloth_share` | 服饰鞋包占比 | 6.4% | c_cloth_gmv / m_gmv |
| `c_cloth_delta` | 服饰鞋包增量 | 2,957 | c_cloth_gmv - 上月同类目 |
| `c_cloth_prev` | 服饰鞋包上月成交额 | 92,801 | SUM(amount) WHERE order_date IN 2026-10 AND status IN ('paid','shipped') AND category='服饰鞋包' |
| `c_beauty_gmv` | 美妆个护成交额 | 44,243 | SUM(amount) WHERE order_date IN 2026-11 AND status IN ('paid','shipped') AND category='美妆个护' |
| `c_beauty_share` | 美妆个护占比 | 3.0% | c_beauty_gmv / m_gmv |
| `c_beauty_delta` | 美妆个护增量 | -2,468 | c_beauty_gmv - 上月同类目 |
| `c_beauty_prev` | 美妆个护上月成交额 | 46,711 | SUM(amount) WHERE order_date IN 2026-10 AND status IN ('paid','shipped') AND category='美妆个护' |
| `c_food_gmv` | 食品生鲜成交额 | 11,794 | SUM(amount) WHERE order_date IN 2026-11 AND status IN ('paid','shipped') AND category='食品生鲜' |
| `c_food_share` | 食品生鲜占比 | 0.8% | c_food_gmv / m_gmv |
| `c_food_delta` | 食品生鲜增量 | -2,616 | c_food_gmv - 上月同类目 |
| `c_food_prev` | 食品生鲜上月成交额 | 14,410 | SUM(amount) WHERE order_date IN 2026-10 AND status IN ('paid','shipped') AND category='食品生鲜' |
| `h_app_gmv` | APP渠道成交额 | 822,827 | SUM(amount) WHERE order_date IN 2026-11 AND status IN ('paid','shipped') AND channel='APP' |
| `h_app_share` | APP渠道占比 | 55.3% | h_app_gmv / m_gmv |
| `h_mp_gmv` | 小程序渠道成交额 | 347,772 | SUM(amount) WHERE order_date IN 2026-11 AND status IN ('paid','shipped') AND channel='小程序' |
| `h_mp_share` | 小程序渠道占比 | 23.4% | h_mp_gmv / m_gmv |
| `h_web_gmv` | 网页渠道成交额 | 316,381 | SUM(amount) WHERE order_date IN 2026-11 AND status IN ('paid','shipped') AND channel='网页' |
| `h_web_share` | 网页渠道占比 | 21.3% | h_web_gmv / m_gmv |
| `m_delta_total` | 环比总增量 | 304,934 | m_gmv - m_gmv_prev |
| `a_1_share` | 手机数码占增量比 | 72.9% | 类目增量 / m_delta_total |
| `a_2_share` | 家用电器占增量比 | 27.8% | 类目增量 / m_delta_total |
| `a_3_share` | 服饰鞋包占增量比 | 1.0% | 类目增量 / m_delta_total |
| `a_4_share` | 美妆个护占增量比 | -0.8% | 类目增量 / m_delta_total |
| `a_5_share` | 食品生鲜占增量比 | -0.9% | 类目增量 / m_delta_total |
| `a_top_share` | 首要贡献类目占比 | 72.9% | a_1_share |
| `d_peak_gmv` | 单日成交额峰值 | 142,084 | SUM(amount) WHERE order_date IN 2026-11-11 AND status IN ('paid','shipped') |
| `m_daily_avg` | 本月日均成交额 | 49,566 | m_gmv / 30 天 |

## 八、校验结果

- 本报告共 74 个业务数字，全部由计算引擎产出并登记 commit 到 `report_cell`；
- 回扫校验：用独立代码路径（`csv` 模块 + `Decimal`）重算，逐一比对，差异 0 处；
- 报告内出现的所有数字均已登记，未发现无来源数字（详见 `verify_output.txt`）。

> 本报告由确定性计算引擎生成，**大模型未参与任何数字的产生**。模型若被启用，只允许输出「算哪个指标、怎么比、怎么写结论」的结构化规格。