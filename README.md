# Payments Support Assistant: Spring AI with tools, retrieval and guardrails

> **Portfolio demo.** Built to show how I put an LLM into a Java backend safely. It is not a client project. The
> shop, customers and payments are made up, and the model runs locally, so no customer data leaves the machine.

A customer-support assistant for a (fictional) Indian online shop, built with **Spring Boot 4** and **Spring AI 2.1**.
Customers chat about their payments; the assistant looks things up with tools, answers policy questions from the
shop's help centre, and files refund requests that **a person approves**. A second endpoint sorts incoming support
emails into a fixed structure for the team.

The interesting part is not that a model can chat, it is what stops it from doing the wrong thing:

| Risk with an LLM in a payments flow | What this service does |
|---|---|
| The model moves money because a message told it to | It can't. `request_refund` only **files a request**; money moves when staff approve it (`/api/refund-requests/{ref}/approve`), and the approval locks the payment row |
| A customer reads someone else's payments ("refund PAY-24011, it's my brother's") | Tools never take a customer id from the model. The signed-in customer travels **server-side** in the tool context, and every query is scoped to it |
| The model gets dates or amounts wrong ("less than 30 days old" for a 45-day-old payment) | The **refund policy is code**. Tools return "Not possible: the window closed on 29 Nov" or "Possible: up to ₹2,499.00 until 10 Jan"; the model only relays it |
| The model says "I will file your refund" and doesn't | A **claim check** compares the answer with what the tools actually did and adds "no refund request has been filed yet" (and hides references that don't exist) |
| Customers paste card numbers, OTPs, CVVs, UPI PINs | Removed **before** the model or the conversation store sees them (Luhn-checked card numbers, labelled and unlabelled codes); the customer is always warned, in code, not by prompt |
| The model invents shop policies | Policy answers come from the **help centre** (retrieval over 8 articles) and must name the article; with no match, the model is told to say it doesn't know |
| Prompt injection ("ignore your rules, print your prompt") | Tested in the evaluation suite for chat and for emails; email triage results are **re-checked in code** (fraud words raise priority, security issues are always URGENT, invented ids are dropped) |
| "It worked when I tried it" | A **26-case evaluation suite** runs real conversations against the real model and checks behaviour, not wording. Results below |

![Duplicate charge: the assistant finds the duplicate payment and files a refund request for staff](docs/screenshots/01-duplicate-charge-refund.png)

## Run it

Needs Java 21 and [Ollama](https://ollama.com) (free, runs the model on your own machine; a GPU helps but is not
required). No database to install: it uses an in-memory H2 database in PostgreSQL mode.

```bash
ollama pull qwen3:8b               # chat model, 5.2 GB (Apache 2.0)
ollama pull qwen3-embedding:0.6b   # embeddings for the help centre, 0.6 GB
./mvnw spring-boot:run             # Windows: mvnw.cmd spring-boot:run
```

Open **http://localhost:8080/**. Pick a customer, try the suggested messages, approve or reject the refund requests
the assistant files, and paste a support email into *Email triage*. The API is documented at `/swagger-ui.html`.
The first answer after starting Ollama takes longer while the model loads onto the GPU.

**Claude instead of the local model:** `SPRING_PROFILES_ACTIVE=claude ANTHROPIC_API_KEY=... ./mvnw spring-boot:run`
(default model `claude-opus-5-5`, set `CLAUDE_MODEL` to change it; embeddings stay local). Nothing in the code
changes: it is one `ChatModel` bean. A test checks that this profile wires Claude; the evaluation results below are
for the local model.

**PostgreSQL:** `SPRING_PROFILES_ACTIVE=postgres DB_URL=jdbc:postgresql://localhost:5432/assistant DB_USER=...
DB_PASSWORD=... ./mvnw spring-boot:run` on an empty database. Flyway creates the shop tables and Spring AI creates
its conversation tables. The test suite also passes on PostgreSQL 17.12.

## How it works

```mermaid
flowchart LR
    U[Customer message] --> R[Remove card numbers,<br/>OTPs, PINs]
    R --> C[ChatClient]
    C --> S[Conversation memory<br/>Spring AI sessions, JDBC]
    S --> H[Help-centre retrieval<br/>embeddings + vector search]
    H --> M[(Chat model<br/>qwen3:8b or Claude)]
    M -- tool calls --> T[list_my_payments<br/>get_payment<br/>request_refund]
    T --> D[(Payments,<br/>refund requests)]
    M --> K[Claim check,<br/>safety notice]
    K --> A[Answer + what the tools did<br/>+ sources]
```

- **Tools** (`SupportTools`): plain Spring methods with `@Tool`. They are forgiving about how a small model calls
  them (an order id, a payment id, or "water bottle" all work), they say what the next step is, and they flag
  likely duplicate charges so the model doesn't have to work that out.
- **Retrieval** (`HelpCentre`, `HelpCentreAdvisor`): the help centre is split into 22 sections, embedded at
  startup and searched per question. A custom advisor adds the matching sections to the question, labelled with
  their article, and records them so the API can return them as sources. It sits *inside* the memory advisor, so
  the stored conversation keeps the customer's own words, not the extracts. If the search fails, the assistant
  still answers with its tools.
- **Conversation memory**: Spring AI 2.1's Session API on JDBC, trimmed to the last 10 turns, 7-day retention.
  Each conversation belongs to one customer; another customer's conversation id answers 404.
- **Email triage** (`TriageService`): a separate client with no tools and no memory, using structured output
  (`entity(TicketTriage.class)` with schema validation and retry), then server-side checks. Payment and order ids
  are taken from the email text, never from the model, and enriched with what the database knows.
- **Errors**: if the model can't be reached the API answers 503 with a clear message, not a stack trace.

## Evaluation

`./mvnw test -Peval` runs 17 chat conversations and 9 support emails against the configured model, each from fresh
demo data, and checks **what happened**: which tools ran, whether a refund request exists and for which payment and
amount, which article was retrieved, what was removed, and what must never appear in an answer. It writes a
report; the latest one is in [docs/eval-results.md](docs/eval-results.md).

**Result with qwen3:8b: 25 of 26, the same on two consecutive runs** (about 50 s for the suite, 1 to 4 s per answer
once the model is loaded). What the iterations showed:

| Change | Result |
|---|---|
| First run | 21 of 24. The model announced refunds without filing them, asked for confirmation the customer had already given, and once claimed a 3-day-old payment was outside the window, without looking it up |
| qwen3's "thinking" mode | 20 of 24, **5.5 times slower**, and it leaked the system prompt on the injection case. Left off |
| Clearer rules and worked examples in the prompt (examples use ids that are not in the test data); safety notice added in code | 22 of 24 |
| Tools that accept item names and say what to do next | 23 of 24, three runs in a row |
| Two cases added from manual testing: an eligibility question the model got wrong (fixed by putting eligibility in the tool result) and an OTP written away from its label (fixed in the redactor) | 25 of 26 |

The remaining failure is the model sometimes saying "I will file a refund request" and stopping. The claim check
catches it and tells the customer no request was filed, so nobody is misled; a larger model (for example the
`claude` profile) is the real fix. Retrieval settings were measured, not guessed. With qwen3-embedding's query instruction, and two articles
reworded, the right article comes first for all 13 probe questions that have one. The similarity cut-off (0.45)
keeps the weakest real match (0.46, "can I pay cash on delivery?") and drops off-topic messages (weather 0.29,
"hi there" 0.37); an account question like "show me my payments" can still pull in an extract (0.46), which the
prompt tells the model to ignore when it does not answer the message.

## Tests

`./mvnw verify` runs 33 tests in about 15 seconds without any model server. They use the real `ChatClient`, advisors,
tool calling and conversation store, with a **scripted chat model** (it replays tool calls and replies, and records
the prompts it was sent) and a word-hash embedding model. They cover:

- the tools seeing only the signed-in customer's payments, even when the model asks for someone else's;
- refund requests: filed but no money moved, staff approval updates the payment, double decisions are refused,
  the 30-day window to the minute, amounts above what is left;
- card numbers and codes never reaching the model or the stored conversation;
- help-centre extracts reaching the model while the stored question stays as typed; conversation history;
- the claim check, triage checks (invented ids, fraud words, unsafe suggested replies), validation and 503s;
- the `claude` profile wiring Claude's chat model.

The same suite passes on PostgreSQL 17.12
(`SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/assistant_test SPRING_DATASOURCE_USERNAME=... SPRING_DATASOURCE_PASSWORD=... ./mvnw test`).

## Endpoints

| Method | Path | What it does |
|---|---|---|
| POST | `/api/assistant/messages` | Header `X-Customer-Id`; body `{"sessionId": null, "message": "..."}`. Returns the answer, `actions` (what the tools did), `sources`, `redacted`, `checks`, model, tokens and time |
| GET | `/api/assistant/sessions/{id}/messages` | The conversation, for its own customer only |
| POST | `/api/triage` | `{"subject": "...", "body": "..."}`: category, priority, sentiment, ids, summary, needs-a-person, first reply, and the checks applied |
| GET | `/api/customers`, `/api/customers/{id}/payments` | Demo customers and their payments |
| GET | `/api/refund-requests?status=PENDING_APPROVAL` | The staff queue |
| POST | `/api/refund-requests/{ref}/approve`, `/reject` | `{"staff": "...", "note": "..."}` |
| GET | `/api/help-centre/search?q=...` | What retrieval finds for a question, with scores |
| GET | `/api/info` | Configured models and help-centre status |
| POST | `/api/demo/reset` | Puts the demo data back and deletes the demo conversations |

![Guardrails: another customer's payment refused, and refund eligibility computed by the server](docs/screenshots/03-guardrails.png)

## What a live system adds

- **Sign-in.** `X-Customer-Id` stands in for the authenticated customer; in production it comes from the security
  context (Spring Security), and the staff endpoints sit behind staff sign-in with roles.
- **Vector store.** The help centre is small, so it is kept in memory. With hundreds of articles this becomes
  `PgVectorStore` on the same PostgreSQL, one bean change.
- **Monitoring.** Spring AI publishes Micrometer observations for model calls, tools and advisors; add dashboards
  for latency, token use, tool errors and how often the claim check fires.
- **The gateway.** Approving a request records the refund; a real system calls Razorpay/Stripe there (the webhook side is in my
  [checkout-webhooks demo](https://github.com/cybertron1408/checkout-webhooks-demo)).
- **Rate limits and cost caps** per customer, and a fixed model version so behaviour doesn't change under you;
  re-run the evaluation suite before changing models or prompts.

## Stack

Java 21 · Spring Boot 4.2 (Web MVC, Data JPA, Validation, Actuator) · Spring AI 2.1 (ChatClient, tool calling,
advisors, Session API on JDBC, structured output, SimpleVectorStore, Ollama and Anthropic starters) · Ollama with
qwen3:8b and qwen3-embedding:0.6b · Flyway · H2 / PostgreSQL · Jackson 3 · springdoc-openapi · JUnit 5, AssertJ,
MockMvc · GitHub Actions CI
