# 00. Сценарий первого полезного результата

Документ описывает, **что именно становится полезным для пользователя и когда**. Всё остальное в этом
тестовом задании (UX-прототип, план API, события аналитики) построено вокруг этого текста.

---

## Персона

**Аня, 27 лет, Москва.** Работает дизайнером, платит с карты.

- У неё есть подписки: кино-сервис, облако, доставка еды. Плюс пару приложений, которые она
  «пробовала один раз» и которые продолжают списываться.
- Она не знает ни общую сумму, ни названия получателей. Ощущение: «уходит много, но непонятно за что».
- Она не готова отдавать доступ к банку незнакомому приложению на первом же экране.
- Мотивация установить: подруга сказала, что нашла две платные подписки, о которых забыла.

Аня — не «энтузиаст финансов». Это типичный пользователь воронки, который приходит за ответом на один
вопрос и уходит, если ответа нет сразу.

---

## Что считаем «первым полезным результатом»

Определение, которое дальше используется как метрика эксперимента:

> **Первый полезный результат** = на экране появляется **конкретная сумма в месяц** и **хотя бы один
> опознанный получатель списания**, **до** того как приложение запросило доступ к банку или
> регистрацию.

Три обязательные части, иначе это не ценность, а обещание:

| Часть | Почему обязательна |
|---|---|
| Число («1 240 ₽ в месяц») | Без цифры экран — это анкета, а не результат |
| Имена списаний («Кино+ 599 ₽ · кино.plus») | Цифра без источника не проверяется пользователем и не вызывает доверия |
| Никакого доступа к банку на этом шаге | Именно это и есть проверяемое изменение потока |

В коде это два события: `insight_viewed` (факт показа экрана, даже пустого) и **`useful_insight_viewed`**
— первичная метрика, которая срабатывает только если на экране непустая сумма и хотя бы один кандидат.
Экран инсайта сам сообщает о показе (`InsightShown`), а reducer гарантирует, что оба события случаются
**ровно один раз** на установ (`insightLogged` в состоянии).

---

## Рука A — текущий поток (базовая линия)

`install → регистрация → подключение банка → ночной синк → инсайт`

| t | Что видит Аня | Что происходит в UDF-цикле |
|---|---|---|
| T+0 с | Иконка, открытие приложения | `AppOpened` → эффекты `RequestAssignment`, `RequestQuestions`, трек `install_opened` |
| T+3 с | «Подключить банк»: объяснение, список банков | `VariantAssigned(Control)` форсирует `ScreenStep.ConnectBank` — нового экрана Аня не увидит никогда |
| T+6 с | Регистрация: телефон + SMS-код | внешний мир: `POST /v1/auth/session` |
| T+9 с | Выбор банка, согласие на доступ | `BankSelected("bank_1")` → эффект `RequestBankLink` |
| T+11 с | «Ждём данные. Синк занимает до 24 часов» | `BankConnected` (линк подтверждён сервером) → `ScreenStep.SyncPending`, трек `account_connected` |
| T+11 ч … T+27 ч | Приложения Аня не открывает: обещанных данных нет | ожидание внешней системы, никаких действий пользователя |
| **T+27 ч** | Первый инсайт, причём часто пустой (`FlowPhase.EmptyResult`) | `SyncAcknowledged` → `Insight` → `insight_viewed`; `useful_insight_viewed` **не** появляется |

**Момент полезности в базовой линии: T+27 ч** (медиана TTV). Между установкой и цифрой — 4 экрана,
регистрация, SMS, согласие на доступ к банку и сутки ожидания. Именно здесь воронка теряет людей:
`install 100% → signup 62% → connect 38% → sync 31% → insight 18%`.

---

## Рука B — проверяемый поток «сначала ценность»

`install → быстрый аудит из 3 вопросов → инсайт с цифрой → (по желанию) банк`

| t | Что видит Аня | Что происходит в UDF-цикле |
|---|---|---|
| T+0 с | То же открытие | `AppOpened`; сервер присылает руку в `POST /v1/auth/session` → `experiment_assigned` |
| T+2 с | Welcome: «За 40 секунд посчитаем, сколько уходит на подписки», подзаголовок «Без подключения банка и без регистрации» |_questions уже в состоянии (`QuestionsReceived`)_ |
| T+8 с | Tap «Посчитать» → вопрос 1 из 3 с плитками-иконками | `FlowStarted` → `ScreenStep.QuickAudit` (эффектов нет) |
| T+10 с … T+38 с | Три экрана по одному вопросу, ~10 секунд каждый: «За что из этого вы платите каждый месяц?», «Что ещё повторяется каждый месяц?», «Чем из этого вы пользуетесь по факту?» | `AnswerSelected(...)` — мультивыбор: повторный тап снимает ответ, q3 одиночная; после ответа на текущий вопрос «Далее» → `QuestionAdvanced`; **первый** ответ emits `Track(audit_started)` (тест `first answer emits audit_started, next answer does not`) |
| T+41 с | Tap «Посчитать» на вопросе 3 из 3 (до этого кнопки «Посчитать» нет) | `AuditSubmitted` → эффект `RunAudit(request, idempotencyKey = auditAttemptId)`, часы `auditStartedAtMs` |
| T+44 с | Экран не меняется, но заявка уже в пути | `POST /v1/onboarding/quick-audit` (Idempotency-Key = `audit-1`) |
| **T+45 с** | **«Первый результат»: 1 240 ₽ в месяц, 14 880 ₽ в год · 3 подписки, строка «Оценка примерная…», плитки «Кино+ 599 ₽», «Облако 149 ₽», «Доставка 492 ₽» с прогресс-полосками доли** | `AuditReceived` → `ScreenStep.Insight`, `FlowPhase.Ready`; экран сообщает `InsightShown` → `insight_viewed` + **`useful_insight_viewed`** (цифра выведена из ответов тем же правилом, что и мок-сервер: `data/mock/RecurringCatalog`) |
| T+52 с … T+72 с | Аня отмечает «Моя подписка» / «Не моё» на двух плитках | `ChargeConfirmed`, `ChargeDismissed` — выбор живёт в state (mutually exclusive наборы); крупная цифра пересчитывается по оставшимся плиткам; отправка feedback на сервер — вне объёма этой реализации |
| T+80 с | Tap «Подключить банк» — уже по своему желанию | `ConnectBankRequested` → `insight_cta_clicked(entry_point=insight)`, затем `BankSelected` → `account_connect_started` |
| T+1 д | Аня возвращается проверить «мои» подписки | `retention_d1` (событие и payload определены и тестированы; привязка к хост-жизненному циклу — вне объёма) |

**Момент полезности в проверяемой руке: T+45 c** — показ непустого результата, то есть
`useful_insight_viewed`; целевая медиана TTV ≤ 72 с (45 с до экрана + до ~27 с Аня разбирает
кандидатов). Считается от `install_opened`, поэтому в событии есть `elapsed_since_install_ms`.

**Разница: 27 ч против ~72 с — примерно в 1 350 раз раньше.** Именно это и покупают четыре экрана,
убранных из начала потока.

---

## Почему Aня досматривает до конца в руке B

1. **Нет запроса цены до пользы.** Регистрация, SMS и доступ к банку идут *после* цифры.
2. **40 секунд — проверяемое обещание.** Тест `time to value is measured on the primary metric, not
   asserted by hope` держит границу измерения: `elapsed_since_install_ms ≤ 10 минут` на событии
   `useful_insight_viewed` (целевая медиана — ≤ 72 с, см. TTV-таблица в `docs/01-experiment-brief.md`).
3. **Результат можно опровергнуть.** Плитки с именами получателей Аня может подтвердить или снять —
   поэтому цифра не выглядит выдуманной: экран подписывает её как примерную оценку по типовым
   тарифам (`Copy.InsightEstimate`), а снятая плитка убирает свои рубли из крупной цифры.
4. **Пустой результат не тупик.** Если аудит не нашёл кандидатов, экран всё равно инсайт
   (`FlowPhase.EmptyResult`, «0 ₽ · пока нет данных») с одним CTA — тест
   `empty result shows the insight screen but is not a useful insight`: экран есть, полезности нет.
5. **Ошибки не сжигают прогресс.** При офлайне ответы сохраняются (`FlowPhase.Offline`), повтор
   использует тот же `Idempotency-Key` — тесты `offline keeps answers...` и
   `failed audit is tracked and retry reuses the same idempotency key`.

---

## Карта UDF-цикла сценария

| Действие (из UI) | Эффект | Внешний мир | Действие обратно |
|---|---|---|---|
| `AppOpened` | `RequestAssignment`, `RequestQuestions`, `Track(install_opened)` | `POST /v1/auth/session`, `POST /v1/onboarding/questions` | `VariantAssigned`, `QuestionsReceived` |
| `FlowStarted` | — (только смена шага) | — | — |
| `AnswerSelected` (первый) | `Track(audit_started)` | — | — |
| `AnswerSelected` (мультивыбор) | — (toggle ответа в state) | — | — |
| `QuestionAdvanced` | — (только если текущий вопрос отвечен) | — | шаг `QuickAudit`, следующий вопрос |
| `AuditSubmitted` | `RunAudit(request, idempotencyKey = auditAttemptId)` только при отвеченных всех вопросах | `POST /v1/onboarding/quick-audit` | `AuditReceived` / `AuditRejected` |
| `InsightShown` (экран) | `Track(insight_viewed)` + `Track(useful_insight_viewed)` если результат непустой | аналитика | — |
| `ChargeConfirmed` / `ChargeDismissed` | — (пересчитывается `visibleMonthlyRub()` на экране) | — | — |
| `ConnectBankRequested` | `Track(insight_cta_clicked)` только когда шаг = Insight | — | шаг `ConnectBank`, `connectEntryPoint` |
| `BankSelected` | `RequestBankLink`, `Track(account_connect_started)` | `POST /v1/connections(/mock)` | `BankConnected` → `Track(account_connected)` / `BankConnectFailed` → `Track(account_connect_failed)` |
| `SyncAcknowledged` | — | — | шаг `Insight` |

Навигация нигде не вызывается напрямую: экран выбирается из `AuditState.step` — это проверяет тест
`state is the only source of navigation`.

---

## Что из этого видно на экране (для UX-прототипа)

Экраны прототипа (`shared/src/commonMain/kotlin/ru/moneyaudit/ui/screens/`): тёмный фон `#14151F`,
панели `#232432`, плитки `#2C2D3D` (выбранная `#3B3D52`), контур `#34364A`, акцент `#E4572E`,
крупная цифра 36sp light, контурные иконки (`AppIcons`, нарисованы кодом на `Canvas`), подписи групп
«Вопрос 1 из 3», «Кандидаты на отмену», прогресс-полоски доли расхода.

Тексты — часть продукта и лежат в одном месте: `shared/src/commonMain/kotlin/ru/moneyaudit/audit/Copy.kt`.
Они проверяются UI-тестами (`ScreenUiTest`), а не только глазами.

---

## Связь с тестами

| Утверждение из сценария | Тест |
|---|---|
| Рука B доходит до цифры без банка | `AuditFlowTest.candidate flow produces the first useful result and the full event chain` |
| `useful_insight_viewed` — первичная метрика, ровно один раз, с бэндом вместо сырой суммы | `AuditFlowTest.useful_insight_viewed is the primary metric and it fires once with a band, not a raw sum` |
| Экран без результата не считается полезным | `AuditFlowTest.empty result shows the insight screen but is not a useful insight` |
| Аудит не отправляется до ответа на все три вопроса | `AuditFlowTest.audit is not sent until every question is answered` + `AuditReducerTest.submit with incomplete answers never reaches the api` |
| TTV измерим и ограничен 10 минутами | `AuditFlowTest.time to value is measured on the primary metric, not asserted by hope` |
| Базовая линия медленная из-за синка | `AuditFlowTest.control flow time to value is dominated by the sync wait` |
| Пустой результат остаётся ценным экраном | `AuditReducerTest.empty audit result moves to insight in empty phase` + `ScreenUiTest.empty insight is an explicit state, not a broken screen` |
| Цифра на экране = сумма не отвергнутых плиток | `AuditReducerTest.dismissed charges recompute the total the user sees` + `ScreenUiTest.dismissed charge is dimmed and the headline number follows what the user kept` |
| «1 240 ₽ и три подписки» воспроизводится настоящими ответами | `KtorAuditClientTest.the advertised result is reproducible from the real answers, not a fixture` |
| Экран = чистая функция состояния | `ScreenUiTest.render is a pure function of state - the same state renders the same tree` |
| Дивергенция A/B видна в дереве UI | `ScreenUiTest.ab divergence is visible in the rendered tree, not only in the reducer` |
