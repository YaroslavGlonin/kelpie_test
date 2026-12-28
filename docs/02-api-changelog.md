# 02. План изменения API

**Контракт в коде:** `shared/src/commonMain/kotlin/ru/moneyaudit/data/AuditApi.kt` (интерфейс + Ktor-клиент)
и `data/ApiDtos.kt` (DTO). Клиент и серверные фикстуры (`data/mock/MockBackend.kt`) описывают один и тот
же контракт — расхождение было бы видно тестам `KtorAuditClientTest`.

**Версия контракта:** `Api-Version: 2026-12-01` (`ApiContract.ApiVersion`).

---

## Принципы изменения

1. **Только additive.** Ни одно поле, эндпоинт или значение не удаляются и не меняют тип. Старый клиент
   не должен заметить релиза.
2. **Все новые поля опциональны и имеют `default`.** В DTO это `= emptyList()`, `= true`, `= 0`:
   сервер может их не отдать, клиент не упадёт (`ApiJson` дополнительно включает
   `ignoreUnknownKeys = true` — новые поля на ответе не ломают старого клиента).
3. **Руку назначает сервер.** Клиент не рандомизирует сам; локальный бакет — деградация, а не норма
   (см. `docs/01-experiment-brief.md`, §7).
4. **Все запросы мутирующие — POST с явной семантикой повтора.** Повтор без дедупликации не должен
   создавать второй аудит: `Idempotency-Key`.

---

## 1. `POST /v1/auth/session` — анонимная сессия (изменение запроса)

Что было обязательно: телефон + пароль. Что добавляется: анонимная сессия до регистрации.

```http
POST /v1/auth/session
Api-Version: 2026-12-01
X-App-Version: 1.0.0
X-Install-Id: 01JZ...  (stable per install, UUIDv7)
Content-Type: application/json

{
  "installId": "01JZ...",
  "anonymous": true          // NEW, default false
}
```

| Поле | Тип | Default | Назначение |
|---|---|---|---|
| `installId` | string | обязателен | единица рандомизации и субъект аналитики (стабильный на установ; в этой реализации генерируется `HashingIdGenerator`/host-параметром, в продукте — UUID из keychain, вне объёма) |
| `anonymous` | boolean | `false` | `true` = создать анонимную сессию, без телефона и пароля |

**Ответ (старый + новые поля):**

```json
{
  "sessionId": "sess_...",
  "installId": "01JZ...",
  "experiments": [                                   // NEW
    { "experimentId": "exp_2026_12_first_value_quick_audit", "variant": "B", "layer": "onboarding" }
  ],
  "flags": { "quickAuditEnabled": true }             // NEW
}
```

- `experiments[]` — назначенные руки. Пустой массив = сервер не назначил → клиент уходит в локальный
  бакет (`AssignmentSource.LocalBucket`).
- `variant` вне известного списка → Control (`Variant.fromWire`), никогда «неизвестный поток».
- `flags.quickAuditEnabled = false` = kill switch: все **новые** установки идут в Control.
- **Совместимость:** старый клиент игнорирует неизвестные поля; новый клиент при отсутствии полей
  берёт defaults и ведёт себя как раньше.

---

## 2. `POST /v1/onboarding/quick-audit` — новый эндпоинт

Считает оценку повторяющихся списаний по ответам на 3 вопроса. Работает без подключения банка.

```http
POST /v1/onboarding/quick-audit
Idempotency-Key: audit-1                 // обязателен
Api-Version: 2026-12-01
X-Install-Id: 01JZ...
Content-Type: application/json

{
  "installId": "01JZ...",
  "answers": [
    { "questionId": "q1_recurring", "optionId": "o_media",    "category": "media" },
    { "questionId": "q1_recurring", "optionId": "o_cloud",    "category": "cloud" },
    { "questionId": "q1_recurring", "optionId": "o_delivery", "category": "delivery" },
    { "questionId": "q2_extra",     "optionId": "o_other",    "category": "other" },
    { "questionId": "q3_usage",     "optionId": "u_half",     "category": "other" }
  ]
}
```

Ответы — по одному объекту на **отмеченный вариант**: мультивыбор даёт несколько ответов на один
`questionId`, одиночный выбор (`multiSelect: false`) — ровно один.

```json
{
  "auditId": "audit_...",
  "recurring": [
    { "id": "c_kino", "name": "Кино+",   "providerHint": "кино.plus",      "monthlyRub": 599, "confidence": "high",   "category": "media" },
    { "id": "c_cloud", "name": "Облако",  "providerHint": "cloud.ru",     "monthlyRub": 149, "confidence": "high",   "category": "cloud" },
    { "id": "c_delivery", "name": "Доставка","providerHint": "market.delivery", "monthlyRub": 492, "confidence": "medium", "category": "delivery" }
  ],
  "monthlyTotalRub": 1240,
  "yearlyTotalRub": 14880,
  "currency": "RUB"
}
```

| Правило | Значение |
|---|---|
| `Idempotency-Key` | обязателен. Повтор с тем же ключом возвращает **тот же** результат (HTTP 200), не новый аудит. Повтор с другим телом и тем же ключом → `409` |
| Ключ на клиенте | `auditAttemptId` создаётся **один раз на цикл аудита** (`ids.next("audit")` = `audit-<fnv1a>`), `AuditRetry` переиспользует его — тест `retry reuses the idempotency key so a repeat cannot create a second audit` |
| Ответы | минимум один вариант на **каждый** из `questions.size` (3) вопросов: ответы q1+q2 без q3 → `422 {"reason":"answers_incomplete"}`. Клиент до 422 не доводит: UI держит кнопку «Посчитать» до ответа на все три вопроса, reducer страхует контракт (`if (!state.allQuestionsAnswered())`) — тест `submit with incomplete answers never reaches the api` |
| Как считается результат | категория ответа совпадает с категорией кандидата: отмеченная категория порождает кандидатов этой категории, `monthlyTotalRub` = сумма кандидатов, никогда независимое число. Правило живёт в одном месте — `data/mock/RecurringCatalog` (его же использует мок-сервер), поэтому 1 240 ₽ из примера выше воспроизводится настоящими ответами (тест `the advertised result is reproducible from the real answers, not a fixture`) |
| Результат | до **12 кандидатов**; `recurring = []` — валидный ответ (не ошибка): клиент показывает `FlowPhase.EmptyResult` |
| `confidence` | `high` / `medium` / `low` — определяет, показывает ли плитка «Моя подписка» по умолчанию |
| `monthlyRub` | целые рубли. Типовые тарифы категории, а не списания с карты: экран подписывает сумму как примерную оценку (`Copy.InsightEstimate`). В аналитику уходит только бэнд (`AmountBand`), никогда сырая сумма |
| Таймаут клиента | `requestTimeoutMillis = 8_000`, `connectTimeoutMillis = 4_000` (`HttpClients.forEngine`) |
| 404 на эндпоинте | контрактная ошибка: `AuditApiException(ServerError, "http_404")` → `audit_failed` (тест `404 on quick audit is a contract error the client maps to a server failure`). Фичу сервер включает/выключает флагом `quickAuditEnabled`, а не 404 |
| 5xx / timeout | `AuditApiException(FailureReason.ServerError / Timeout)` → `audit_failed` + экран ошибки с «Повторить», прогресс ответов сохраняется |

---

## 3. Существующие эндпоинты — без изменений, но с новыми заголовками

`POST /v1/onboarding/questions` (список вопросов теперь приходит с сервера, чтобы конфигурацию можно
было менять без релиза) и `POST /v1/connections/mock` (замена на реальный провайдер-линк — вне рамок
этого задания) получают те же заголовки: `Api-Version`, `X-App-Version`, `X-Install-Id`.

Ответ `questions` дополняется одним additive-полем:

```json
{ "id": "q3_usage", "multiSelect": false, "options": [ /* u_all · u_half · u_none */ ] }
```

| Поле | Семантика |
|---|---|
| `multiSelect` | `true` (default) — по плитке можно кликать повторно, ответ снимается; экран показывает подсказку «Можно выбрать несколько». `false` — выбор один, новый тап заменяет прежний. Старый клиент поле не читает и продолжает работать как раньше |

Заголовки — часть контракта, они добавляются centrally в `HttpClients.forEngine` (`defaultRequest`),
а не в каждом вызове:

| Заголовок | Зачем |
|---|---|
| `Api-Version: 2026-12-01` | сервер знает, какой контракт ожидает клиент |
| `X-App-Version` | разрез метрик по версиям; отсекает старые сборки из анализа |
| `X-Install-Id` | серверная sticky-рука и дедупликация событий |
| `Idempotency-Key` | только на `quick-audit` |

---

## 4. Схема ошибок (единая для всех эндпоинтов)

| HTTP | Семантика | Что делает клиент |
|---|---|---|
| `400` | невалидный JSON | `AuditApiException(ServerError)` — баг клиента, логируется |
| `401` | сессия недействительна | `ServerError`; анонимная сессия не требует авторизации — перевыпуск сессии вне объёма этой реализации |
| `404` | эндпоинт недоступен | `ServerError("http_404")` → `audit_failed`; отсутствие `experiments[]` в сессии → локальный бакет |
| `409` | идемпотентный конфликт | `ServerError` → экран ошибки с «Повторить» |
| `422` | `answers_incomplete` | локальная валидация не должна этого допускать; если пришло — экран ошибки |
| `429` | rate limit | `ServerError`; фаза `Offline` управляется явным `FailureReason.Offline` (хост-детектор связности / мок-профиль), не кодом ответа |
| `5xx` / timeout | сервер/сеть | `FailureReason.ServerError` / `Timeout` → `audit_failed` |

---

## 5. Ролл-аут

| Этап | Доля установов | Что проверяется |
|---|---|---|
| dark | 0% (сервер отдаёт `variant: "A"` всем) | контракт жив, клиент не сломан, `experiment_assigned` есть у всех |
| dogfood | внутренний билд | полный событийный поток на устройстве, `audit_completed` |
| canary | 1% → 5% | guardrails: `audit_failed_rate`, crash-free, `assignment_source` |
| эксперимент | 50/50 | основной прогон (`docs/01-experiment-brief.md`) |
| откат | kill switch `quickAuditEnabled = false`, без релиза | новые установки → Control |

## 6. Что **не** делается в этом изменении

- Никаких удалений полей и никаких `BREAKING`.
- `POST /v1/auth/session` не удаляется и не меняет поведение для зарегистрированных пользователей.
- Реальный банк-линк (Tinkoff/DS/OTP) — отдельная работа, здесь остаётся `/v1/connections/mock`.
- Аналитика собирается через существующий транспорт; новых эндпоинтов для событий нет.
