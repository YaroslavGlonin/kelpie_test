# Куда уходят деньги — первый полезный результат до подключения банка

**Kotlin Multiplatform + Compose Multiplatform.**
В текущем потоке 82% установов не доходят до первого инсайта (медиана TTV — 27 ч). Приложение за
~40 секунд показывает оценку подписочных расходов **до** регистрации и доступа к банку; изменение
проверяется как A/B-эксперимент: activation 18% → ≥22%, TTV 27 ч → ≤72 с без просадки подключения.

Всё приложение и все тесты — в `shared/src/commonMain` / `commonTest` (2 778 + 1 893 строк);
платформенные модули — каркас входа без логики. **96 автотестов зелёные**:

```bash
./gradlew :shared:testAndroidHostTest   # unit + A/B + API + UI (JDK 21 из local.properties)
```

## Артефакты задания → где лежат → как проверить

| Пункт | Артефакт | Проверка |
|---|---|---|
| Сценарий «первого результата» | [`docs/00-scenario.md`](docs/00-scenario.md): персона, таймлайн, UDF-цикл | `AuditFlowTest` (14): сквозные сценарии обеих рук |
| UX-экраны (тёмная тема, плитки, акцент #E4572E, крупные цифры) | 5 экранов в [`shared/.../ui/`](shared/src/commonMain/kotlin/ru/moneyaudit/ui) | `ScreenUiTest` (18) + `ThemeContrastTest` (4) на реальных composable |
| План изменения API | [`docs/02-api-changelog.md`](docs/02-api-changelog.md) + DTO в `data/` | `KtorAuditClientTest` (10): клиент против мок-бекенда по этому контракту |
| События аналитики | [`docs/03-event-dictionary.csv`](docs/03-event-dictionary.csv) + `analytics/Analytics.kt` | `AnalyticsPayloadTest` (9) + `MoneyTest` (1): payload-снапшоты |

## Эксперимент (кратко; полный brief — [`docs/01`](docs/01-experiment-brief.md))

- `exp_2026_12_first_value_quick_audit`, слой `onboarding`; единица — `install_id`; руку назначает
  сервер (`POST /v1/auth/session → experiments[]`), на клиенте sticky.
- **Primary:** `activation_rate` = доля установов с `useful_insight_viewed` за 24 ч (18% → ≥22%).
  **TTV:** медиана `elapsed_since_install_ms` в `useful_insight_viewed` ≤ 72 с.
- MDE +4 п.п., α=0.05, power 0.8 → ≈1 570 установов на руку; ≥14 дней, interim только для остановки.
- Guardrails: `account_connect_rate` (по `account_connected`) не ниже базы; `audit_failed_rate` ≤ 5%;
  crash-free ≥ 99.5%; `error_fallback+local_bucket` ≤ 3% (видно по `assignment_source`).
- Деградация всегда в Control без релиза: kill switch `flags.quickAuditEnabled`, ошибка API,
  неизвестный `variant`.

Три принципа, из которых собран словарь событий:

- **намерение ≠ факт экрана:** `insight_viewed` (экран показан, даже пустой) отделён от
  `useful_insight_viewed` (сумма > 0 и есть не отвергнутый кандидат) — иначе пустой экран
  засчитал бы активацию candidate-руке;
- **намерение ≠ подтверждение:** `account_connect_started` и `account_connected` — guardrail по
  второму;
- **суммы в аналитику никогда не уходят сырыми** — только бэндами `lt_500 / 500_1500 / 1500_5000 / gt_5000`.

## API: три аддитивных изменения, без BREAKING (подробно — docs/02)

1. `POST /v1/auth/session`: запрос `anonymous: true`; ответ дополнен `experiments[]` и
   `flags.quickAuditEnabled`.
2. Новый `POST /v1/onboarding/quick-audit` с обязательным `Idempotency-Key` — повтор не создаёт
   второй аудит; пустой список кандидатов — валидный ответ.
3. `POST /v1/onboarding/questions` отдаёт `multiSelect` — правило выбора живёт на сервере.

Мок-сервер `data/mock/MockBackend.kt` (Ktor `MockEngine`, профили Success / Empty / ServerError /
Offline / Timeout) отвечает по этому же контракту; правило «ответы → кандидаты» в
`data/mock/RecurringCatalog.kt` общее у мока и тестов — «1 240 ₽/мес и 3 подписки» выводится из
настоящих ответов, а не из фикстуры.

## Архитектура: один UDF-контракт

```
UI dispatch(action) → Store → Reducer (чистый) → state' + effects* → Coordinator → API / analytics
                       state.stateFlow → UI;  навигация = только AuditState.step
```

- Reducer не знает сеть, аналитику и навигацию — только описывает эффекты (`AuditReducerTest` 24).
- Эффекты — `Channel(UNLIMITED)` с одним потребителем-координатором: UI не может «случайно»
  съесть эффект.
- Send gate в двух местах: UI не даёт отправить аудит без трёх ответов, reducer страхует контракт —
  422 не покидает клиент.
- `AppClock` и `IdGenerator` инжектятся: TTV и длительность аудита измеримы детерминированными
  тестами, без sleep.
- Koin ровно один раз, в composition root (`AppGraphFactory`); каждый граф — изолированная
  `koinApplication`, `start()` идемпотентен.

## Структура

```
shared/src/
  commonMain/kotlin/ru/moneyaudit/   24 файла, 2 778 строк — всё приложение
    core/       Store.kt, Primitives.kt (Clock / IdGenerator / FNV), AppScope.kt
    audit/      AuditFlow.kt (State / 19 Action / 5 Effect), AuditReducer, AuditCoordinator, Copy.kt
    ab/         Experiments.kt (Variant, Bucketing 1000 бакетов, ExperimentService, KillSwitch)
    analytics/  Analytics.kt (12 событий sealed-классом, payload-билдер, buffered tracker)
    data/       ApiDtos, AuditApi (Ktor), Mappers, DefaultQuestions,
                mock/MockBackend, mock/RecurringCatalog
    di/         AppModule, AppGraphFactory — Koin только здесь
    ui/         theme, components (иконки Canvas-примитивами, плитки/цифры/прогресс),
                screens, AppRoot
  commonTest/   10 файлов, 1 893 строк, 96 тестов
  androidHostTest/, iosMain/, iosTest/   — логико-пустые actual/каркасы
androidApp/     MainActivity.kt (36 строк) + AGP-конфиг;  iosApp/ MoneyAuditApp.swift (18 строк)
docs/           00-scenario, 01-experiment-brief, 02-api-changelog, 03-event-dictionary.csv, 04-qa-notes
```

## Тесты: 96 зелёных

| Сьют | # | Что проверяет |
|---|---|---|
| `AuditReducerTest` | 24 | таблица переходов, мультивыбор/одиночный выбор, gate submit, идемпотентность, «insight tracked once» |
| `AuditFlowTest` | 14 | обе руки end-to-end на реальном Store + Coordinator (TestScope) |
| `BucketingTest` + `ExperimentServiceTest` | 4 + 8 | баланс 1000 бакетов, server-wins, kill switch, деградация в Control, sticky |
| `KtorAuditClientTest` | 10 | контракт через реальный Ktor-клиент и MockEngine: заголовки, 404/500, defaults |
| `AnalyticsPayloadTest` + `MoneyTest` | 9 + 1 | 12 событий против CSV, primary ≠ факт экрана, суммы-бэнды |
| `AppGraphTest` | 4 | полный цикл через мок-движок, изоляция графов, идемпотентный start |
| `ScreenUiTest` | 18 | реальные composable (`runComposeUiTest`, Robolectric): render = функция state, gate кнопок, A/B-дивергенция, density 200% |
| `ThemeContrastTest` | 4 | контраст палитры ≥ WCAG AA числом |

## Запустить приложение (демо-режим: MockEngine вместо сервера)

```bash
./gradlew :androidApp:assembleDebug && adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk
```

Сменить руку/сценарий — параметры `AppInfo` в `androidApp/.../MainActivity.kt`:
`forceVariant = Variant.Control` (базовый поток), `mockProfile = MockProfile.AuditEmpty` («0 ₽ ·
пока нет данных»), `mockProfile = MockProfile.Offline` (сохранение ответов при потере сети).

## Честные границы

- Единственный expect/actual в проекте — раннер-маркер `PlatformUiTest` (без логики; официальный
  подход JetBrains для Compose UI-тестов common-кода на Android JVM).
- `install_id` в демо приходит от хоста; sticky-id, переживающий удаление (keychain/keystore), —
  host-код вне объёма. FNV-1a достаточен для бакетинга и идемпотентных ключей, но не для
  продакшен install id.
- `iosSimulatorArm64Test` компилируется на Windows, но физически исполняется только на macOS
  (нет Xcode); общая цель — `:shared:checkAll`. APK собран, на живом устройстве не запускался:
  поведение экранов покрыто `ScreenUiTest` под Robolectric. Первый прогон Robolectric ~10 мин
  (качает sandbox), повторные ~20 с.
- Что ещё не в объёме (реальный банк-линк, host-триггер `retention_d1`, offline-детектор и др.) —
  [`docs/04-qa-notes.md`](docs/04-qa-notes.md), §6.

## Стек (зафиксирован в `gradle/libs.versions.toml`)

Kotlin 2.4.20 · Compose Multiplatform 1.13.0 · AGP 9.4.0 (`com.android.kotlin.multiplatform.library`)
· Ktor 3.6.0 (+ MockEngine как демо-транспорт) · Koin 4.2.2 · coroutines 1.10.2 · serialization 1.9.0
· Robolectric 4.18.1 · Gradle 9.6.0 · compileSdk 37.1 / minSdk 24 / targetSdk 36.
