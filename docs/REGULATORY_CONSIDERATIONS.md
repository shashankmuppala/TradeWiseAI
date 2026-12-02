# Regulatory Considerations

**This document is design research, not legal advice.** It records the regulatory boundaries the design follows. Before sharing results with anyone, charging money, or adding order placement, obtain advice from a qualified securities lawyer or compliance professional.

Sources reviewed (December 2026): SEBI (Investment Advisers) Regulations, 2013 as amended; SEBI (Research Analysts) Regulations, 2014 as amended (latest amendment 10 Oct 2026); SEBI circular SEBI/HO/MIRSD/MIRSD-PoD/P/CIR/2025/0000013 dated 4 Feb 2025 on safer retail participation in algorithmic trading and the NSE implementation circular of 5 May 2025; SEBI RA MITC circular of 17 Feb 2025; IAASB guidance on AI tool usage by Investment Advisers; broker API terms (Angel One, Upstox, Zerodha, Dhan); NSE data subscription pages.

## 1. Summary of the design posture

| Constraint | Design response |
| --- | --- |
| Investment advice to clients requires SEBI Investment Adviser registration | Single user, personal use, no clients, no fees |
| Research reports, buy/sell calls, price targets, and stop-loss calls given to clients, other persons, or the public are "research services" requiring Research Analyst registration | Output is visible only to the owner; no publishing, sharing, or groups |
| Algo orders through broker APIs must follow the broker/exchange framework | No order placement code; data-only API usage |
| Broker and exchange market data is licensed for the account holder's own use | Data stored locally; no redistribution |
| Promises of returns are prohibited for regulated entities and misleading generally | No profit claims; disclaimers; validated-versus-hypothesis labelling |

## 2. Investment Adviser regulations

The IA Regulations govern persons who provide investment advice for consideration to clients. Key obligations for registered advisers include qualification and certification, risk profiling and suitability, client agreements, fee limits, record keeping, and, per the IAASB guidance, full responsibility for advice produced using AI tools plus disclosure of the extent of AI use to clients.

**Implication:** A personal tool used by its owner for their own decisions does not provide advice to a client. If the tool's recommendations were ever offered to others (even friends, even free, if it becomes an organised service), the IA and RA regimes must be evaluated before doing so. AI-generated explanations would then also fall under the IA AI disclosure and responsibility rules.

## 3. Research Analyst regulations

The RA Regulations define "research services" to include preparing or publishing research reports, making buy/sell/hold recommendations, giving price targets or stop-loss targets, recommending model portfolios, and providing trading calls, to clients, other persons, groups, or the general public. Internal communications not given to current or prospective clients are excluded from the definition of research report.

TradeWise AI's outputs (entry, stop-loss, target, buy calls) are exactly the kind of content the RA Regulations cover **if communicated to others**. Therefore:

- No sharing features (public links, exports formatted for distribution, group notifications) are built.
- Notifications go only to the owner's own email and Telegram chat; Telegram groups or channels are not supported.
- Screenshots or reports shared on social media, Telegram, or WhatsApp could be treated as research services or trading calls. The UI disclaimer reminds the owner of this.

If the project ever becomes a product for others, expect: RA or IA registration, NISM certification, MITC and terms disclosures, conflict-of-interest disclosures, record keeping, and grievance handling.

## 4. Retail algorithmic trading framework

The February 2025 SEBI circular (implemented by exchanges and brokers through 2025) sets these rules for API-based order flow:

- Brokers are principals; algo providers are their agents and must be empanelled.
- Algo orders carry an exchange-provided unique identifier.
- Self-developed retail algos must be registered through the broker only above an order-per-second threshold; registered algos may be used for the investor's family only.
- Brokers must use vendor/client-specific API keys, static IP whitelisting, OAuth authentication, and two-factor authentication for API access.

**Implication:** These rules apply to order flow. TradeWise AI places no orders, so it does not create algo orders. The roadmap contains no order placement. Adding it later would be a separate project requiring:

- Review of the broker's current algo policy and empanelment status.
- Static IP and OAuth setup per broker rules.
- Exchange algo registration if above the order threshold.
- Kill switch, order limits, and broker-side risk controls.

## 5. Exchange and broker data licensing

- NSE and BSE real-time and historical data redistribution requires exchange licences or an authorised vendor arrangement. Official data products are priced for institutions.
- Broker APIs (Angel One SmartAPI, Upstox, Kite Connect, Dhan) provide data under their terms for the account holder's use. Redistribution, resale, or publishing the data is not permitted.
- The design stores data locally, does not expose it outside `localhost`, and does not scrape exchange websites. Reference files that exchanges publish for download (holiday lists, index constituents, corporate action announcements) are used manually.
- SEBI has also restricted how unregistered persons may use recent market price data in public educational content. This matters only if the owner later publishes analysis; it is another reason the tool has no publishing features.

## 6. Broker API restrictions relevant to this design

| Topic | Practice |
| --- | --- |
| API key scope | Use data-only key categories where the broker offers them (Angel One provides separate Market Feeds and Historical Data key categories) |
| Rate limits | Enforced client-side below published limits; repeated breaches can suspend API access (Upstox states this explicitly) |
| Session handling | Daily login with TOTP or OAuth; tokens stored encrypted |
| Automation of login | Allowed by some brokers via TOTP APIs; storing TOTP secrets is a security trade-off (see [SECURITY_DESIGN.md](SECURITY_DESIGN.md)) |
| Terms review | Re-read each provider's API terms before Phase 2 and whenever a provider announces changes |

## 7. Disclaimers in the product

Shown persistently in the dashboard footer and on every recommendation detail:

> TradeWise AI is a personal analysis tool. Its output is not investment advice or a research report, and it is not provided by a SEBI-registered Investment Adviser or Research Analyst. Recommendations are generated by rules that have not been proven to be profitable. Backtested and paper-trading results are simulated and do not guarantee future returns. Losses can exceed planned risk because of gaps, slippage, and liquidity. All trading decisions and orders are made by the user through their own broker.

Recommendations from strategy versions not yet `VALIDATED_FOR_PAPER` additionally carry: "Strategy not yet validated."

## 8. Taxes and reporting

- Capital gains and intraday (speculative) income are the user's responsibility. The tool shows indicative tax estimates only, clearly labelled.
- No regulatory reporting obligation arises from personal analysis or paper trading.

## 9. Personal data

The tool stores only the owner's own login and broker credentials. India's Digital Personal Data Protection Act applies to processing others' personal data; with a single user processing their own data, obligations are minimal. Adding other users would require a privacy review.

## 10. Triggers that require a fresh regulatory review

1. Sharing recommendations, screenshots, or alerts with anyone else.
2. Allowing another person to log in.
3. Charging money or accepting any consideration, including indirect benefits.
4. Publishing content (blog, social media, Telegram channel) derived from the tool.
5. Adding order placement, GTT, or basket orders.
6. Using a provider's data in any way other than personal analysis.
7. Moving beyond equities into derivatives strategies (additional exchange rules and risk disclosures).

## 11. Open questions for a professional (if the scope changes)

- Whether a free, private tool shared with family members constitutes research services.
- Whether personal use of an automated TOTP login complies with each broker's terms.
- What registration and disclosures would be needed for a subscription product built on this engine.
