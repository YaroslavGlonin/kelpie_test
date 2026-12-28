# 04. QA-заметки: как проверять это приложение

Документ для тестировщика: что уже автоматизировано, что проверять руками, где границы demo-режима.

---

## 1. Что запустить первым

```bash
./gradlew :shared:testAndroidHostTest        # 96 автотестов, ~20 с после первого прогона
./gradlew :androidApp:assembleDebug          # APK demo-режима (MockBackend вместо сервера)
```

Первый прогон `testAndroidHostTest` долгий (~10–12 мин): Robolectric скачивает android-sandbox.
Повторные прогоны — инкрементальные.

Требование к JDK: **21** (уже указан в `local.properties`: `org.gradle.java.home=...\jdk-21`;
тестовые воркеры AGP поднимаются до 21 в `shared/build.gradle.kts`). На JDK 17 Robolectric
с `compileSdk 37` не стартует.

## 2. Что уже закрыто автотестами (96 тестов, все в commonTest)

| Область | Сьют | Кол-во | Что именно проверяется |
|---|---|---|---|
| UDF-переходы | `AuditReducerTest` | 24 | таблица переходов чистая; эффекты не выполняются внутри reducer; мультивыбор/одиночный выбор; гейт submit; `account_connected`/`account_connect_failed`; идемпотентный ключ; кэш руки не трекится дважды |
| Сквозной поток | `AuditFlowTest` | 14 | полная цепочка событий в обеих руках, `useful_insight_viewed` как primary, пустой результат без полезности, TTV-границы, kill switch, offline, retry, «навигация только из state» |
| A/B | `BucketingTest`, `ExperimentServiceTest` | 12 | бакетинг стабильен и сбалансирован; сервер важнее локального бакета; деградация только в Control |
| API-контракт | `KtorAuditClientTest` | 10 | заголовки/идемпотентность/404/500/unknown-fields/defaults; 1 240 ₽ воспроизводится настоящими ответами мока |
| Аналитика | `AnalyticsPayloadTest`, `MoneyTest` | 10 | 12 событий существуют и уникальны; primary и «факт экрана» — разные события; суммы уходят бэндами; сортировка ключей payload |
| DI/граф | `AppGraphTest` | 4 | граф собирается без пропущенных биндингов; два графа не делят состояние; `start()` идемпотентен |
| UI | `ScreenUiTest` | 18 | реальные composable рендерятся под Robolectric; гейт «Далее»/«Посчитать»; цифра follows dismissed; A/B-дивергенция видна в дереве; density-200% операционен |
| Тема | `ThemeContrastTest` | 4 | контраст текстовых пар ≥ WCAG AA |

## 3. Ручной прогон на устройстве (demo-режим)

Сервер не нужен: `MockBackend` (Ktor `MockEngine`) отвечает теми же JSON, что описаны в
`docs/02-api-changelog.md`. Профиль и рука задаются в `AppInfo` (`androidApp/.../MainActivity.kt`):

| Параметр `AppInfo` | Значения | Что показывает |
|---|---|---|
| `forceVariant` | `Candidate` / `Control` | проверяемый поток (вопросы → цифра) или базовый (банк → sync → пустой инсайт) |
| `mockProfile` | `Success` | ответы пользователя превращаются в кандидатов правилом `data/mock/RecurringCatalog`: o_media+o_cloud+o_delivery → 1 240 ₽/мес, 14 880 ₽/год, 3 кандидата |
| | `AuditEmpty` | «0 ₽ · пока нет данных» — пустой результат как полноценное состояние экрана |
| | `AuditServerError` | экран ошибки + «Повторить» (тот же `Idempotency-Key`) |
| | `Offline` | экран «ответы сохранены», ответы не теряются |
| | `Timeout` | `audit_failed(reason=timeout)` |

### Сценарий проверки (рука B)

1. Установить/запустить. Ожидаем: Welcome с заголовком «За 40 секунд посчитаем, сколько уходит на
   подписки», подзаголовком «Без подключения банка и без регистрации», плиткой-цитатой. Экрана
   «Подключить банк» на первом экране **нет**.
2. «Посчитать» → вопрос 1 из 3. Проверить: счётчик «Вопрос %d из %d», точки прогресса, плитки с
   контурными иконками, выбранная плитка отличается от неактивной (`#3B3D52` vs `#2C2D3D`), подсказка
   «Можно выбрать несколько» на мультивыборных вопросах.
3. Кнопка неактивна, пока на текущем вопросе нет ни одного ответа (тест `submit gate`).
4. Повторный тап по отмеченной плитке q1/q2 снимает ответ; на q3 («Как вы этим пользуетесь?») подсказки
   нет, и новый тап заменяет прежний выбор.
5. «Далее» переводит к следующему вопросу; «Посчитать» появляется только на вопросе 3 из 3 — до этого
   аудит не отправляется (UI-гейт и страховка в reducer, тест `submit with incomplete answers never
   reaches the api`).
6. «Посчитать» → Loading → Insight: крупная цифра 36sp, подпись «в месяц», строка
   «14 880 ₽ в год · 3 подписки», дисклеймер «Оценка примерная…», плитки кандидатов с
   прогресс-полосками доли. o_media+o_cloud+o_delivery дают ровно 1 240 ₽.
7. «Моя подписка» / «Не моё» на плитке: отклонённая приглушена (`#7A7C92`) и **остаётся** на экране,
   но крупная цифра пересчитывается по оставшимся (сняв o_delivery, видим 748 ₽, а не 1 240 ₽).
8. «Подключить банк» → экран банков; «Позже» → остаёмся на инсайте.
9. Проверить контраст в тёмной теме при scale 200% (тесты `large density…`, но и глазами).

### События, которые должны появиться (в `InMemoryEventSink`, доступен из `AppGraph.eventSink`)

Рука B: `install_opened → experiment_assigned → audit_started → audit_completed → insight_viewed →
useful_insight_viewed → insight_cta_clicked → account_connect_started → account_connected`.
Оба события инсайта — **ровно один раз** на установ, с `monthly_total_band`, а не сырой суммой, и с
`elapsed_since_install_ms`; `useful_insight_viewed` отсутствует, если кандидатов нет (профиль
`AuditEmpty`). `insight_cta_clicked` фиксируется только когда пользователь уже на инсайте: «Позже» на
Welcome — не клик по CTA инсайта.

Рука A (`forceVariant = Control`): `experiment_assigned(variant=A) → account_connect_started →
account_connected → insight_viewed(monthly_total_band=lt_500)`; `useful_insight_viewed` не появляется;
шаг QuickAudit недоступен вообще.

## 4. Граничные случаи — чем проверять

| Случай | Автоматизировано | Ручная проверка |
|---|---|---|
| Офлайн во время аудита | `offline keeps answers so the user does not lose progress` | Airplane mode во время Loading: ответы сохранены, «Повторить» создаёт **тот же** Idempotency-Key |
| 500 на quick-audit | `500 on quick audit maps to server_error and the flow can retry` | профиль `AuditServerError` |
| Двойной submit | `submit runs audit with an idempotency key…` + мок-бекенд отдаёт тот же ответ | быстро тапать «Посчитать»: второго аудита нет (`same idempotency key returns the same audit…`) |
| Сервер не отдал руку | `missing server assignment falls back to a deterministic local bucket` | — |
| Kill switch | `server kill switch forces control even when the client is bucketed to candidate` | сменить `KillSwitchHolder` в DI |
| Неизвестный `variant` на проводе | `unknown wire variant is read as control` | — |
| Пересессия: «перещёлкивание» руки | `assignment is cached - a second call cannot flip the arm mid-session` | перезапуск приложения в той же сессии |
| Пустой результат | `empty audit result moves to insight in empty phase` + `empty insight is an insight_viewed but not a useful_insight_viewed` | профиль `AuditEmpty`: экран есть, `insight_viewed` есть, `useful_insight_viewed` нет |
| Неполные ответы | `submit with incomplete answers never reaches the api` | на вопросе 2 из 3 кнопка подписана «Далее» и не отправляет аудит |
| «Не моё» меняет цифру | `dismissed charges recompute the total the user sees` | отклонить доставку → заголовок 748 ₽ вместо 1 240 ₽ |
| «Позже» на Welcome | `welcome later routes to the baseline flow without faking an insight cta` | `insight_cta_clicked` не появляется до инсайта |

## 5. Что автоматизацией проверить нельзя (проверять руками на устройстве)

- Реальный офлайн/реальный таймаут (в тестах это профили mock, не радиомодуль).
- Настоящий рендер шрифтов и системной тёмной темы ( Robolectric рендерит логическое дерево).
- iOS-цель: `./gradlew :shared:iosSimulatorArm64Test` — **только на macOS** (Windows эту цель не
  собирает); на этой машине **не выполнялась**.
- Поведение после убиения приложения процессом (persisted install_id — вне объёма, см. README).

## 6. Известные ограничения объёма (не баги)

- `install_id` не переживает удаление приложения: demo-значение из `AppInfo`; настоящий keychain —
  вне объёма (host-код).
- `retention_d1` определён как событие и payload, но не привязан к хост-жизненному циклу.
- Feedback по плиткам (`ChargeConfirmed/Dismissed`) живёт в state; отправка на сервер — вне объёма.
- Банк-линк мок (`/v1/connections/mock`, `syncEtaHours = 24`) — реальный провайдер вне объёма.
