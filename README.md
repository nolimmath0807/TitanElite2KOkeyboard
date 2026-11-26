<div align="center">

# ⌨️ T2E Kika 한글 (두벌식 물리 키보드 패치)

**Unihertz Titan 2 Elite 기본 키보드(Kika v167) 복제본에 물리 키보드 한글 두벌식 입력을 추가한 개조판**

![Platform](https://img.shields.io/badge/device-Unihertz%20Titan%202%20Elite-blue)
![OS](https://img.shields.io/badge/OS-Android%2016-green)
![Language](https://img.shields.io/badge/lang-smali%20%2B%20Java-orange)
![License](https://img.shields.io/badge/license-MIT-black)

[개요](#개요) · [기능](#기능) · [설치 및 빌드](#설치-및-빌드) · [사용법](#사용법) · [한계](#한계) · [Original English README](#️-titanelite2rukeyboard) · [Русский](#русский)

</div>

## 개요

이 저장소는 [0x3654의 TitanElite2RUkeyboard](https://github.com/0x3654/TitanElite2RUkeyboard)(MIT 라이선스)를 바탕으로 Unihertz Titan 2 Elite 기본 IME(`com.iqqijni.bbkeyboard`, Kika v167)의 복제본에 **표준 한글 두벌식 물리 키보드 입력**을 넣은 개조판입니다.

- 루팅 없이 설치할 수 있도록 별도 패키지(`com.iqqijni.bbkeyboardko`, 앱 이름 **“Kika 한글”**)로 복제하고 자체 서명합니다. 원본 Kika 앱은 건드리지 않습니다.
- Kika 내부 언어는 기본 EN 상태를 유지하고, 주입한 `jc.Hangul` + `jc.Tail` 클래스(`classes2.dex`)가 물리 키 입력을 가로채 두벌식 조합을 수행합니다.
- 러시아어 글자표 패치(`patches/h3-b.smali`)는 적용하지 않습니다.

## 기능

| 동작 | 결과 |
|---|---|
| 기본 키 입력 | 표준 한글 두벌식 배열(`ㄱ~ㅎ`, `ㅏ~ㅣ`, 겹모음 7종, 겹받침 11종, 받침 이동)을 지원합니다. |
| `Shift` + `Q W E R T O P` | 쌍자음 `ㅃ ㅉ ㄸ ㄲ ㅆ` 및 모음 `ㅒ ㅖ`를 입력하며 `ㄸ ㅃ ㅉ` 받침 불가 규칙을 자동 적용합니다. |
| `Q W E R T O P` 길게 누름 | 직전 입력 자모를 쌍자음·`ㅒ`·`ㅖ`로 변환합니다. 겹모음(`왜`·`웨` 등) 입력 중에는 겹모음을 깨뜨리지 않고 유지하며, 반복 입력은 1회 변환 후 삼키고 `onKeyUp` 훅으로 키 해제 시 눌림 상태를 초기화합니다. |
| **Alt+Space** | 한글 ⇄ EN을 즉시 전환합니다. 조합 중인 글자는 자동 확정되며 토스트로 `"한글"` 또는 `"EN"`을 표시합니다. |
| **Ctrl+Space** | Kika 기본 동작을 유지해 화면 키보드를 표시하거나 숨깁니다. |
| **DEL (백스페이스)** | 조합 중에는 획 단위로 삭제(`닭→달→다→ㄷ→""`)하고 버퍼가 비면 기본 삭제 동작을 전달합니다. |
| 비밀번호 입력란 | `EditorInfo.inputType` 비밀번호 계열(text/visible/web/number password)에서는 한글 조합을 자동으로 비활성화합니다. |

## 설치 및 빌드

Docker 없이 Linux/WSL 로컬 환경에서 바로 실행합니다.

### 준비물

- USB 디버깅이 켜진 Unihertz Titan 2 Elite(원본 IME **v167**)가 필요합니다.
- JDK 17이 필요합니다. `mise`가 설치돼 있으면 스크립트가 자동으로 `eval "$(mise env -s bash)"`를 불러옵니다.
- `python3`, `curl`, `openssl`이 필요합니다.
- `adb`가 필요합니다. 기본값은 `adb`이며, `scripts/common.sh`가 `ADB` 경로의 `.exe` 확장자를 기준으로 Windows `adb.exe`를 판별해 `wslpath -w`를 적용합니다.

> [!NOTE]
> `apktool 2.12.1` jar와 Android `build-tools r34`(d8, zipalign, apksigner)는 첫 실행 시 `build/tools/` 아래에 자동으로 내려받아 캐시합니다.

### 테스트·빌드·설치 순서

```bash
# 0. 두벌식 오토마타 및 Tail Java 8 컴파일·단위 테스트를 실행합니다(기기 불필요).
./scripts/test.sh

# 1. 기기 IME 버전(v167)을 확인하고 원본 APK 추출, 디코딩, 패치, 키스토어 생성을 진행합니다.
./scripts/decode-patch.sh

# 2. Hangul/Tail 컴파일(classes2.dex)과 서명된 dist/kika-ko.apk 빌드를 진행합니다.
./scripts/build.sh

# 3. 기기에 덮어쓰기 설치를 우선 시도하고 "Kika 한글" 입력기를 활성화·선택합니다.
./scripts/install.sh
```

Windows의 `adb.exe`를 사용해야 하는 WSL 환경에서는 다음처럼 실행합니다.

```bash
ADB=/mnt/c/platform-tools/adb.exe ./scripts/decode-patch.sh
./scripts/build.sh
ADB=/mnt/c/platform-tools/adb.exe ./scripts/install.sh
```

- `scripts/decode-patch.sh`는 캐시된 APK 여부와 무관하게 기기의 IME 버전(`v167`)을 항상 확인하며, 버전을 읽지 못하거나 일치하지 않으면 중단합니다. 미검증 버전으로 강제 진행할 때는 `./scripts/decode-patch.sh --allow-untested-version`처럼 명시적 옵션을 사용합니다.
- `scripts/install.sh`는 `adb install -r` 덮어쓰기 설치를 우선해 기존 설정과 데이터를 보존합니다. 서명 충돌이 발생했을 때만 데이터 삭제 경고와 사용자 확인을 거쳐 재설치합니다.

> [!IMPORTANT]
> 서명 키스토어(`build/titan-ko.keystore`)와 비밀번호 파일(`build/titan-ko.pass`)은 쌍으로 생성됩니다. 분실 시 서명 불일치로 덮어쓰기 업데이트가 불가능하므로 두 파일을 안전한 위치에 함께 백업하세요.

## 사용법

- 설치 직후 기본 모드는 **한글**입니다. 바로 물리 키보드로 두벌식 한글을 입력할 수 있습니다.
- **Alt+Space**를 누르면 한글 ⇄ EN 모드를 전환합니다. 전환 시 조합 중인 글자는 자동 확정되고 화면에 `"한글"` 또는 `"EN"` 토스트가 표시됩니다.
- 한 손 입력 중 쌍자음(`ㅃ ㅉ ㄸ ㄲ ㅆ`)이나 `ㅒ`·`ㅖ`가 필요하면 해당 키를 길게 누르거나 `Shift`와 함께 누르세요. `왜`·`웨` 같은 겹모음 입력 중 길게 누르더라도 겹모음은 깨지지 않고 유지됩니다.
- 스페이스, 엔터, 숫자·기호, 방향키, Alt/Ctrl 조합을 누르면 조합 중이던 글자를 먼저 확정한 뒤 원래 키를 전달합니다.

## 한계

> [!NOTE]
> 실제 기기 구조와 펌웨어 제약에서 비롯된 알려진 한계입니다.

- **Flick typing 불가.** 물리 키 터치패드 스와이프 제스처는 펌웨어 오버레이의 허용 목록(`config_touchpadImeCandidateBarOffsets`)에 원본 패키지명(`com.iqqijni.bbkeyboard`) 하나만 하드코딩돼 있어 복제 패키지(`com.iqqijni.bbkeyboardko`)에서는 동작하지 않습니다. 자세한 원인은 [reference/flick-typing-notes.md](reference/flick-typing-notes.md)를 참고하세요.
- **재부팅 후 입력기 재선택 필요.** 펌웨어 속성(`ro.agui.inputmethod_default`) 때문에 기기를 재부팅하면 기본 입력기가 원본 Kika로 초기화됩니다. 재부팅 뒤 시스템 설정에서 **“Kika 한글”**을 다시 선택하거나 `adb shell ime set`으로 재지정해야 합니다.
- **Kika 한국어 추천 단어 없음.** 기본 Kika 엔진에 한국어 사전이 없고 본 개조판은 엔진을 EN 상태로 둔 채 물리 키 입력만 조합하므로, 한국어 추천 단어·자동 완성·오타 교정은 제공하지 않습니다.
- **IME v167 기준.** 스말리 훅은 `scripts/apply-hooks.py`가 기기에서 받은 원본 스말리의 키 처리 메서드 4곳 첫머리에 끼워 넣습니다. 같은 v167이라도 빌드마다 난독화 이름이 달라 `patches/`의 통째 교체 파일은 쓰지 않습니다. `scripts/decode-patch.sh`는 캐시된 APK 여부와 무관하게 기기의 IME 버전(`v167`)을 항상 확인하며, 버전을 읽지 못하거나 v167과 다르면 경고를 출력하고 중단합니다. 미검증 버전으로 강제 진행하려면 `--allow-untested-version` 옵션을 명시적으로 전달해야 합니다.

## 원 저작자 및 라이선스

이 프로젝트는 **0x3654**의 `TitanElite2RUkeyboard`를 기반으로 한국어 두벌식 지원을 추가한 파생물이며, 원본과 동일하게 MIT 라이선스([LICENSE](LICENSE))를 따릅니다. 패치된 산출물은 Unihertz 기기에 사전 탑재된 IQQI/Kika IME에서 파생되므로 본인 기기에서의 개인 용도로만 사용하세요.

---

<div align="center">

# ⌨️ TitanElite2RUkeyboard

**Standard ЙЦУКЕН on the Unihertz Titan 2 Elite physical keyboard — by patching the stock IME**

![Platform](https://img.shields.io/badge/device-Unihertz%20Titan%202%20Elite-blue)
![OS](https://img.shields.io/badge/OS-Android%2016-green)
![Language](https://img.shields.io/badge/lang-smali%20%2B%20Java-orange)
![License](https://img.shields.io/badge/license-MIT-black)

[What & why](#what--why) · [Layouts](#layouts) · [Features](#features) · [How it works](#how-it-works) · [Reproduce](#reproduce) · [Limitations](#limitations) · [References](#references) · [Читать по-русски](#русский)

</div>

## What & why

The Titan 2 Elite ships with a 26-key physical QWERTY and a Russian layout baked
into its stock IME (IQQI/Kika, `/product/app/KikaInputMethod`). That layout is
**not ЙЦУКЕН** — it is shifted and remapped (`W=У, S=В, X=С, P=Ю, M=Б`), so
anyone with desktop muscle memory is lost. Worse, 7 letters (**Ц Щ Ъ Ы Э Ч Ё**)
cannot be typed at all: Sym, Fn, double-tap and long-press produce nothing
(long-press only uppercases).

The Android-native fix — a KCM keyboard-layout provider — **does not work on
this device**: on the Elite (Android 16) per-language layout assignments never
reach the hardware (they do on the regular Titan 2; see
[mellen9999/titan-layout](https://github.com/mellen9999/titan-layout), where
the provider approach originates).

So this project patches the stock IME itself:

- the stock APK is cloned into an independent package
  (`com.iqqijni.bbkeyboardjc`, shown as **“Kika ЙЦУКЕН”**),
- its physical-key letter table is rewritten to standard ЙЦУКЕН,
- a small injected class (`jc.Tail`) adds the missing letters via
  **tap cycling and long-press** on the row-end keys, plus a live
  **RU ⇄ EN toggle on Alt+Space**.

Because it *is* the stock app, every soft-keyboard feature survives:
prediction bar, swipe word-selection, cursor gestures, emoji, voice input.

## Layouts

**Stock firmware** — the RU layout as the phone actually maps it: shifted off
ЙЦУКЕН by one key, and seven letters have no key at all. There is no double-tap
cycling, Sym/Fn give nothing, long-press only uppercases — ц щ ъ ы э ч ё
simply cannot be typed:

![Stock firmware RU layout on the Titan 2 Elite: three key rows shifted by one key (й у к е н г ш з х ю / ф в а п р о л д ж / я с м и т ь б), plus seven dashed ghost keys for the unreachable letters ц щ ъ ы э ч ё, struck through in red](docs/stock-layout.png)

**After the patch** — standard ЙЦУКЕН on all keys. The green corner marks are
the recovered letters: tap the key repeatedly to cycle (`е→ё`, `з→х→ъ`,
`д→ж→э`, `ь→б→ю`), or hold it for the last letter of the cycle. Alt+Space
switches RU ⇄ EN on the fly.

![Patched RU layout: standard йцукен rows (й ц у к е н г ш щ з / ф ы в а п р о л д / я ч с м и т ь) with green corner marks on four keys for the cycled letters: ё, хъ, жэ, бю](docs/patched-layout.png)

## Features

| Action | Result |
|---|---|
| Base keys | Standard ЙЦУКЕН: `Q=Й W=Ц E=У R=К T=Е … Z=Я X=Ч C=С V=М B=И N=Т M=Ь` |
| `P` tap · tap · tap | `з → х → ъ` (cycling, 700 ms window, case preserved) |
| `L` tap · tap · tap | `д → ж → э` |
| `M` tap · tap · tap | `ь → б → ю` |
| `T` tap · tap | `е → ё` |
| Hold `P / L / M / T` | always the farthest letter: `ъ / э / ю / ё` |
| Hold any other key | stock behaviour (uppercase) |
| **Alt+Space** | RU ⇄ EN instantly, in the current field |
| Ctrl+Space | show/hide the on-screen keyboard (stock behaviour) |
| First keypress after install | Russian enables automatically — no setup dance |

## How it works

Three smali hooks + one injected Java class:

1. `HDKeyboardService.onKeyDown(I, KeyEvent)` — first instructions call
   `jc.Tail.onKey(service, event)`; handles multitap cycling, auto-repeat
   long-press, Alt+Space language switching and the first-keypress
   auto-Russian.
2. `HDKeyboardService.onKeyLongPress` — calls `jc.Tail.longPress` (the
   FLAG_LONG_PRESS re-dispatch path).
3. `h3/c.p(KeyEvent)` — delegate into `jc.Tail` (the pipeline delivers a
   *clone* of each KeyEvent here; `jc.Tail` deduplicates by value).
4. `h3/b` — the C-array (2×26 letter table) rewritten to standard ЙЦУКЕН.

`jc.Tail` is compiled to `classes2.dex` (d8, `--release --min-api 21`) and
added to the APK after the apktool build. The live language switch drives the
stock engine through its own internals (`l3/i.y/q`, `m3/b.U()`, `h3/c.t`,
`o()`, engine `k(Locale)`, then a forced `onStartInput`) — documented in
[reference/kika-internals.md](reference/kika-internals.md).

## Reproduce

Prerequisites: a Titan 2 Elite with USB debugging, `adb`, `docker`
(x86_64 images via Rosetta on Apple Silicon).

```bash
./scripts/decode-patch.sh   # pull stock APK, decode, apply patches, make keystore
./scripts/build.sh          # compile jc.Tail, build + sign dist/kika-jc.apk
./scripts/install.sh        # install on device and bind the IME
```

Then type. The first keypress switches the clone to Russian by itself.

> [!IMPORTANT]
> The clone is self-signed and installed **next to** the stock IME (different
> package name) — the stock app stays untouched. After a **phone reboot** the
> ROM resets the default IME to stock (`ro.agui.inputmethod_default`); simply
> reselect “Kika ЙЦУКЕН” in system settings.

## Limitations

> [!NOTE]
> Honest list — these are real behaviours we measured, not guesses.

- Fields that carry English EditorInfo hints (Keep's search box, Chrome's
  omnibox) force the latin layout **by the app's own locale hints** — this is
  stock per-field behaviour of the Kika engine and affects the stock IME too.
- Flick typing (swipe gestures on the physical keys) **does not work with the
  clone** — it is a ROM-level feature (`flick_typing_enabled` is read by
  framework.jar/services.jar); investigation status in
  [reference/flick-typing-notes.md](reference/flick-typing-notes.md).
- Reboot resets the default IME (see above).
- The layout table and hook offsets are verified against IME **v167**;
  a firmware update that bumps the IME likely needs re-patching (the decode
  script re-applies everything from the new stock APK automatically).

## References

- [reference/titan_jcuken.json](reference/titan_jcuken.json) — layout spec
- [reference/stock-layout-map.md](reference/stock-layout-map.md) — extracted stock RU map + device notes
- [reference/kika-internals.md](reference/kika-internals.md) — reverse-engineered Kika engine internals
- [reference/flick-typing-notes.md](reference/flick-typing-notes.md) — flick typing status
- [patches/](patches/) — drop-in patched smali + manifest
- [mellen9999/titan-layout](https://github.com/mellen9999/titan-layout) — the KCM-provider approach (works on regular Titan 2, not on Elite)

## License

MIT © 0x3654 — see [LICENSE](LICENSE). The patched artifacts derive from
Unihertz's preinstalled IQQI/Kika IME and are for personal use on your own
device.

---

# Русский

<div align="center">

**Стандартный ЙЦУКЕН на физической клавиатуре Unihertz Titan 2 Elite — патчем штатной клавиатуры**

[Что и почему](#что-и-почему) · [Раскладки](#раскладки) · [Возможности](#возможности) · [Как устроено](#как-устроено) · [Повторить](#повторить) · [Ограничения](#ограничения-1)

</div>

## Что и почему

Штатная русская раскладка Titan 2 Elite — **не ЙЦУКЕН**: она сдвинута и
перепутана (`W=У, S=В, X=С, P=Ю, M=Б`), пальцы с десктопа не попадают. Хуже —
7 букв (**Ц Щ Ъ Ы Э Ч Ё**) недостижимы вообще — Sym, Fn, двойной тап и
долгое нажатие ничего не дают (долгое нажатие — только заглавная).

Штатный для Android путь — KCM-провайдер раскладок — **на Elite (Android 16)
не работает**: назначения раскладок по языкам до железа не доходят (на обычном
Titan 2 работают; оттуда идея — [mellen9999/titan-layout](https://github.com/mellen9999/titan-layout)).

Поэтому здесь патчится сама клавиатура: стоковый APK клонируется в отдельный
пакет (`com.iqqijni.bbkeyboardjc`, «**Kika ЙЦУКЕН**»), таблица букв для
физклавиатуры переписывается в стандартный ЙЦУКЕН, а встроенный класс
`jc.Tail` добавляет недостающие буквы **циклом по тапам и долгим нажатием**
на крайних клавишах рядов + живой переключатель **RU ⇄ EN на Alt+Space**.
Поскольку это и есть стоковое приложение — сохраняются все его фишки —
строка подсказок, свайпы, эмодзи, голосовой ввод.

## Раскладки

**Сток** — «русская» раскладка, как её реально мапит прошивка: сдвинута от
ЙЦУКЕН на одну клавишу, и у семи букв вообще нет клавиши. Тап-тап нет,
Sym/Fn ничего не дают, долгое нажатие — только заглавная: набрать
ц щ ъ ы э ч ё невозможно никак.

![Стоковая RU-раскладка Titan 2 Elite: три ряда клавиш, сдвинутые на одну клавишу (й у к е н г ш з х ю / ф в а п р о л д ж / я с м и т ь б), плюс семь пунктирных «призрачных» клавиш для недостижимых букв ц щ ъ ы э ч ё, перечёркнутых красным](docs/stock-layout.png)

**После патча** — стандартный ЙЦУКЕН на всех клавишах. Зелёные уголки —
возвращённые буквы: повторные тапы по клавише циклят (`е→ё`, `з→х→ъ`,
`д→ж→э`, `ь→б→ю`), удержание даёт последнюю букву цикла. Alt+Space
переключает RU ⇄ EN на лету.

![Патченная RU-раскладка: стандартный йцукен (й ц у к е н г ш щ з / ф ы в а п р о л д / я ч с м и т ь), зелёные уголки на четырёх клавишах — циклические буквы: ё, хъ, жэ, бю](docs/patched-layout.png)

## Возможности

| Действие | Результат |
|---|---|
| Базовые клавиши | Стандартный ЙЦУКЕН: `Q=Й W=Ц E=У R=К T=Е … Z=Я X=Ч C=С V=М B=И N=Т M=Ь` |
| `P` тап · тап · тап | `з → х → ъ` (цикл, окно 700 мс, регистр сохраняется) |
| `L` тап · тап · тап | `д → ж → э` |
| `M` тап · тап · тап | `ь → б → ю` |
| `T` тап · тап | `е → ё` |
| Зажать `P / L / M / T` | всегда последняя дальняя буква: `ъ / э / ю / ё` |
| Зажать прочие клавиши | как в стоке (заглавная) |
| **Alt+Space** | RU ⇄ EN мгновенно, в текущем поле |
| Ctrl+Space | показать/скрыть экранную клавиатуру (сток) |
| Первый знак после установки | русский включается сам — без настройки |

## Как устроено

Три смали-хука + один внедрённый класс: `HDKeyboardService.onKeyDown` (весь
цикл тапов, автоповтор, Alt+Space, авто-русский), `onKeyLongPress`
(перезапуск FLAG_LONG_PRESS), `h3/c.p()` (дубль события — дедупликация по
значению), таблица C в `h3/b` → ЙЦУКЕН. `jc.Tail` компилируется в
`classes2.dex` и добавляется после сборки apktool. Живое переключение языка
гоняет штатный движок через его же внутренности — вся карта движка в
[reference/kika-internals.md](reference/kika-internals.md) (там же — все
грабли: клонирование KeyEvent, лаг коммита, пер-полевая локаль).

## Повторить

Нужны: Titan 2 Elite с USB-отладкой, `adb`, `docker`.

```bash
./scripts/decode-patch.sh   # слить стоковый APK, декодировать, наложить патчи, создать ключ
./scripts/build.sh          # собрать и подписать dist/kika-jc.apk
./scripts/install.sh        # поставить на телефон и включить
```

Первое же нажатие клавиши само включит русский.

> [!IMPORTANT]
> Клон подписан своим ключом и ставится **рядом** со стоком (другое имя пакета)
> — сток не трогается. После **перезагрузки телефона** прошивка возвращает
> стоковую клавиатуру по умолчанию (`ro.agui.inputmethod_default`) — просто
> заново выберите «Kika ЙЦУКЕН» в настройках.

## Ограничения

> [!NOTE]
> Честный список — всё это измерено на живом устройстве.

- Поля с английскими подсказками локали (поиск в Keep, омнибокс Chrome)
  принудительно дают латиницу — это штатное поведение движка Kika для таких
  полей, у стоковой клавиатуры то же самое.
- Flick typing (свайпы по клавишам) с клоном **не работает** — это фича
  прошивки (`flick_typing_enabled` читают framework.jar/services.jar);
  статус расследования — [reference/flick-typing-notes.md](reference/flick-typing-notes.md).
- После перезагрузки телефон возвращается на стоковую клавиатуру (см. выше).
- Таблицы и оффсеты проверены на IME **v167**; обновление прошивки с новой
  версией клавиатуры потребует перепатча (скрипт decode-patch применит всё к
  новому стоковому APK автоматически).

## Лицензия

MIT © 0x3654 — [LICENSE](LICENSE). Патченные артефакты производны от
предустановленной клавиатуры IQQI/Kika (Unihertz) и предназначены для
личного использования на собственном устройстве.
