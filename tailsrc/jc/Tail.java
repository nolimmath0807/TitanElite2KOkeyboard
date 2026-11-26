// Kika IME 물리 키 훅에서 두벌식 한글 조합과 한영 전환을 처리하는 진입점.
package jc;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

public class Tail {
    static final String TAG = "KO-TAIL";

    // android.view.KeyEvent 액션 상수다.
    static final int ACTION_DOWN = 0;
    static final int ACTION_UP = 1;

    // android.view.KeyEvent 키코드 상수다.
    static final int KEYCODE_A = 29;
    static final int KEYCODE_Z = 54;
    static final int KEYCODE_ALT_LEFT = 57;
    static final int KEYCODE_ALT_RIGHT = 58;
    static final int KEYCODE_SHIFT_LEFT = 59;
    static final int KEYCODE_SHIFT_RIGHT = 60;
    static final int KEYCODE_SPACE = 62;
    static final int KEYCODE_DEL = 67;
    static final int KEYCODE_CAPS_LOCK = 115;

    // android.view.KeyEvent 메타 상태 비트마스크다.
    static final int META_SHIFT_MASK = 0x01 | 0x40 | 0x80;
    static final int META_ALT_MASK = 0x02 | 0x10 | 0x20;
    static final int META_SYM_ON = 0x04;
    static final int META_FUNCTION_ON = 0x08;
    static final int META_CTRL_MASK = 0x1000 | 0x2000 | 0x4000;
    static final int META_META_MASK = 0x10000 | 0x20000 | 0x40000;
    static final int META_NON_SHIFT =
        META_ALT_MASK | META_SYM_ON | META_FUNCTION_ON | META_CTRL_MASK | META_META_MASK;
    static final int META_ANY_MODIFIER = META_SHIFT_MASK | META_NON_SHIFT;

    // android.text.InputType 상수다.
    static final int TYPE_MASK_CLASS = 0x0000000F;
    static final int TYPE_MASK_VARIATION = 0x00000FF0;
    static final int TYPE_CLASS_TEXT = 0x00000001;
    static final int TYPE_CLASS_NUMBER = 0x00000002;
    static final int TYPE_TEXT_VARIATION_PASSWORD = 0x00000080;
    static final int TYPE_TEXT_VARIATION_VISIBLE_PASSWORD = 0x00000090;
    static final int TYPE_TEXT_VARIATION_WEB_PASSWORD = 0x000000E0;
    static final int TYPE_NUMBER_VARIATION_PASSWORD = 0x00000010;

    // 훅 진입 경로 식별 상수다.
    static final int SOURCE_ON_KEY = 1;
    static final int SOURCE_P = 2;

    // 리플렉션 호출 실패 센티넬과 공개 안드로이드 타입 캐시다.
    static final Object CALL_FAILED = new Object();
    static final Class<?>[] NO_PARAMS = new Class<?>[0];
    static final Object[] NO_ARGS = new Object[0];
    static final Class<?> INPUT_CONNECTION_CLASS =
        tryLoadClass("android.view.inputmethod.InputConnection");
    static final Class<?> KEY_EVENT_CLASS = tryLoadClass("android.view.KeyEvent");
    static final Class<?> IMS_CLASS =
        tryLoadClass("android.inputmethodservice.InputMethodService");
    static final Class<?> CONTEXT_CLASS = tryLoadClass("android.content.Context");
    static final Class<?> EDITOR_INFO_CLASS =
        tryLoadClass("android.view.inputmethod.EditorInfo");
    static final Class<?> TOAST_CLASS = tryLoadClass("android.widget.Toast");

    static final Hangul hangul = new Hangul();
    static boolean koMode = true;
    static Object lastConn;
    static Object lastService;
    static Object lastToast;

    // 중복 이벤트 판정용 직전 이벤트 기록이다.
    static boolean hasLastEvent = false;
    static long lastEventTime = -1L;
    static int lastEventKeyCode = 0;
    static int lastEventAction = -1;
    static int lastEventRepeat = -1;
    static int lastEventSource = 0;
    static boolean lastEventResult = false;

    // 길게 누름 생명주기 추적 상태다.
    static boolean longPressed = false;
    static int heldKeyCode = 0;
    static long heldDownTime = -1L;

    static {
        log("clinit");
    }

    // HDKeyboardService.onKeyDown 및 onKeyUp 훅 진입점이다.
    public static boolean onKey(Object src, Object ev) {
        try {
            return handleKey(SOURCE_ON_KEY, src, ev);
        } catch (Throwable t) {
            log("E " + t);
            return false;
        }
    }

    // h3/c.p() 훅 진입점이며 개별 필드로 중복 이벤트를 판정한다.
    public static boolean p(Object src, Object ev) {
        try {
            return handleKey(SOURCE_P, src, ev);
        } catch (Throwable t) {
            log("E " + t);
            return false;
        }
    }

    // HDKeyboardService.onKeyLongPress 훅 진입점이다.
    public static boolean longPress(Object service, int keyCode) {
        try {
            if (!koMode) {
                return false;
            }
            if (keyCode < KEYCODE_A || keyCode > KEYCODE_Z) {
                return false;
            }
            rememberService(service);
            Object ic = getConn(service);
            syncConnection(ic);
            if (ic == null) {
                return false;
            }
            if (isPasswordField(service)) {
                finishComposing(ic);
                clearHeld();
                return false;
            }
            // 일반 한글 글자 DOWN이 아니거나 이미 해제된 키의 길게 누름은 가로채지 않는다.
            if (!isSameHeldKey(keyCode, -1L)) {
                return false;
            }
            syncWithEditor(ic);
            if (!isSameHeldKey(keyCode, -1L)) {
                return false;
            }
            if (longPressed) {
                return true;
            }
            Hangul.State savedState = hangul.snapshot();
            int savedHeldKeyCode = heldKeyCode;
            long savedHeldDownTime = heldDownTime;
            boolean savedLongPressed = longPressed;
            longPressed = true;
            if (hangul.shiftLast()) {
                if (!applyToConnection(ic)) {
                    hangul.restore(savedState);
                    heldKeyCode = savedHeldKeyCode;
                    heldDownTime = savedHeldDownTime;
                    longPressed = savedLongPressed;
                    return false;
                }
            }
            return true;
        } catch (Throwable t) {
            log("LP E " + t);
            return false;
        }
    }

    static boolean handleKey(int source, Object src, Object ev) {
        if (ev == null) {
            return false;
        }
        Object etObj = invokePublic(ev, KEY_EVENT_CLASS, "getEventTime");
        long evt = (etObj instanceof Long) ? ((Long) etObj).longValue() : -1L;
        Object actObj = invokePublic(ev, KEY_EVENT_CLASS, "getAction");
        Object repObj = invokePublic(ev, KEY_EVENT_CLASS, "getRepeatCount");
        Object kcoObj = invokePublic(ev, KEY_EVENT_CLASS, "getKeyCode");
        if (!(actObj instanceof Integer)
                || !(repObj instanceof Integer)
                || !(kcoObj instanceof Integer)) {
            return false;
        }
        int action = ((Integer) actObj).intValue();
        int repeat = ((Integer) repObj).intValue();
        int keyCode = ((Integer) kcoObj).intValue();

        // 복제된 KeyEvent 중복 호출은 재처리 없이 원 이벤트 결과를 반환한다.
        if (isDuplicateEvent(source, evt, keyCode, action, repeat)) {
            return lastEventResult;
        }

        boolean result = false;
        try {
            result = processKey(src, ev, action, repeat, keyCode);
            return result;
        } finally {
            recordLastEvent(source, evt, keyCode, action, repeat, result);
        }
    }

    static boolean isDuplicateEvent(
        int source,
        long evt,
        int keyCode,
        int action,
        int repeat
    ) {
        if (!hasLastEvent || evt < 0L) {
            return false;
        }
        if (evt != lastEventTime
                || keyCode != lastEventKeyCode
                || action != lastEventAction
                || repeat != lastEventRepeat) {
            return false;
        }
        return (source == SOURCE_P && lastEventSource == SOURCE_ON_KEY)
            || source == lastEventSource;
    }

    static void recordLastEvent(
        int source,
        long evt,
        int keyCode,
        int action,
        int repeat,
        boolean result
    ) {
        hasLastEvent = evt >= 0L;
        lastEventTime = evt;
        lastEventKeyCode = keyCode;
        lastEventAction = action;
        lastEventRepeat = repeat;
        lastEventSource = source;
        lastEventResult = result;
    }

    static boolean processKey(Object src, Object ev, int action, int repeat, int keyCode) {
        rememberService(src);

        // ACTION_UP에서는 모드나 연결과 무관하게 현재 눌린 키 상태를 해제한다.
        if (action == ACTION_UP) {
            if (heldKeyCode == keyCode) {
                clearHeld();
            }
            return false;
        }

        // ACTION_DOWN 외 액션은 기본 처리로 넘긴다.
        if (action != ACTION_DOWN) {
            return false;
        }

        Object msObj = invokePublic(ev, KEY_EVENT_CLASS, "getMetaState");
        int meta = (msObj instanceof Integer) ? ((Integer) msObj).intValue() : 0;
        Object dtObj = invokePublic(ev, KEY_EVENT_CLASS, "getDownTime");
        long downTime = (dtObj instanceof Long) ? ((Long) dtObj).longValue() : -1L;

        Object ic = getConn(src);
        syncConnection(ic);

        // Alt+Space는 한영 모드를 전환하며 Ctrl+Space는 Kika 기본 동작을 유지한다.
        if (keyCode == KEYCODE_SPACE
                && (meta & META_ALT_MASK) != 0
                && (meta & (META_CTRL_MASK | META_META_MASK)) == 0) {
            if (repeat == 0) {
                finishComposing(ic);
                koMode = !koMode;
                clearHeld();
                log("mode=" + (koMode ? "KO" : "EN"));
                showToast(src, koMode ? "\uD55C\uAE00" : "EN");
            }
            return true;
        }

        if (!koMode) {
            return false;
        }
        if (ic == null) {
            return false;
        }

        // 비밀번호 입력란에서는 한글 조합을 수행하지 않는다.
        if (isPasswordField(src)) {
            finishComposing(ic);
            clearHeld();
            return false;
        }

        // Shift와 CapsLock 자체 눌림은 조합을 끊지 않는다.
        if (keyCode == KEYCODE_SHIFT_LEFT
                || keyCode == KEYCODE_SHIFT_RIGHT
                || keyCode == KEYCODE_CAPS_LOCK) {
            return false;
        }

        // 커서 이동이나 외부 편집으로 인한 조합 상태 불일치를 보정한다.
        syncWithEditor(ic);

        // DEL(67)은 메타 키가 있으면 조합 확정 후 넘기고 일반 DEL만 조합 백스페이스를 수행한다.
        if (keyCode == KEYCODE_DEL) {
            if ((meta & META_ANY_MODIFIER) != 0) {
                clearHeld();
                finishComposing(ic);
                return false;
            }
            if (!hangul.isComposing()) {
                clearHeld();
                return false;
            }
            Hangul.State savedState = hangul.snapshot();
            int savedHeldKeyCode = heldKeyCode;
            long savedHeldDownTime = heldDownTime;
            boolean savedLongPressed = longPressed;
            clearHeld();
            if (hangul.backspace()) {
                if (applyToConnection(ic)) {
                    return true;
                }
                hangul.restore(savedState);
                heldKeyCode = savedHeldKeyCode;
                heldDownTime = savedHeldDownTime;
                longPressed = savedLongPressed;
                return false;
            }
            return false;
        }

        // a-z 글자 키는 Shift 외 메타 키가 없을 때만 한글로 조합한다.
        boolean isLetter = keyCode >= KEYCODE_A && keyCode <= KEYCODE_Z;
        boolean hasNonShiftMeta = (meta & META_NON_SHIFT) != 0;
        if (isLetter && !hasNonShiftMeta) {
            if (repeat > 0) {
                if (!isSameHeldKey(keyCode, downTime)) {
                    return false;
                }
                if (longPressed) {
                    return true;
                }
                Hangul.State savedState = hangul.snapshot();
                int savedHeldKeyCode = heldKeyCode;
                long savedHeldDownTime = heldDownTime;
                boolean savedLongPressed = longPressed;
                longPressed = true;
                if (hangul.shiftLast()) {
                    if (!applyToConnection(ic)) {
                        hangul.restore(savedState);
                        heldKeyCode = savedHeldKeyCode;
                        heldDownTime = savedHeldDownTime;
                        longPressed = savedLongPressed;
                        return false;
                    }
                }
                return true;
            }
            Hangul.State savedState = hangul.snapshot();
            int savedHeldKeyCode = heldKeyCode;
            long savedHeldDownTime = heldDownTime;
            boolean savedLongPressed = longPressed;
            longPressed = false;
            heldKeyCode = keyCode;
            heldDownTime = downTime;
            char latin = (char) ('a' + (keyCode - KEYCODE_A));
            boolean shift = (meta & META_SHIFT_MASK) != 0;
            hangul.input(latin, shift);
            if (!applyToConnection(ic)) {
                hangul.restore(savedState);
                heldKeyCode = savedHeldKeyCode;
                heldDownTime = savedHeldDownTime;
                longPressed = savedLongPressed;
                return false;
            }
            return true;
        }

        // Alt 단독 눌림은 Alt+Space나 Alt+기호 직전일 수 있으므로 다음 키에서 확정한다.
        if (keyCode == KEYCODE_ALT_LEFT || keyCode == KEYCODE_ALT_RIGHT) {
            return false;
        }

        // 그 밖의 키는 조합을 확정한 뒤 기본 처리로 넘긴다.
        clearHeld();
        finishComposing(ic);
        return false;
    }

    static boolean isSameHeldKey(int keyCode, long downTime) {
        if (heldKeyCode == 0 || heldKeyCode != keyCode) {
            return false;
        }
        if (heldDownTime >= 0L && downTime >= 0L && heldDownTime != downTime) {
            return false;
        }
        return true;
    }

    static void clearHeld() {
        longPressed = false;
        heldKeyCode = 0;
        heldDownTime = -1L;
    }

    static void syncConnection(Object ic) {
        if (ic != lastConn) {
            hangul.reset();
            clearHeld();
            lastConn = ic;
        }
    }

    static void syncWithEditor(Object ic) {
        if (!hangul.isComposing()) {
            return;
        }
        String comp = hangul.composing();
        Object before = invokePublic(
            ic,
            INPUT_CONNECTION_CLASS,
            "getTextBeforeCursor",
            new Class<?>[]{int.class, int.class},
            new Object[]{Integer.valueOf(comp.length()), Integer.valueOf(0)}
        );
        if (before == CALL_FAILED || before == null || !before.toString().endsWith(comp)) {
            finishComposing(ic);
            clearHeld();
            return;
        }
        reassertComposingRegion(ic, comp.length());
    }

    // 앱이 조합 중 글자를 혼자 확정해 조합 영역이 사라지면 다음 글자가 덧붙어 "ㅇ우"가 되므로 영역을 다시 지정한다.
    static void reassertComposingRegion(Object ic, int len) {
        Object st = invokePublic(
            ic,
            INPUT_CONNECTION_CLASS,
            "getSurroundingText",
            new Class<?>[]{int.class, int.class, int.class},
            new Object[]{Integer.valueOf(len), Integer.valueOf(0), Integer.valueOf(0)}
        );
        if (st == CALL_FAILED || st == null) {
            return;
        }
        Object off = invokePublic(st, null, "getOffset");
        Object selStart = invokePublic(st, null, "getSelectionStart");
        Object selEnd = invokePublic(st, null, "getSelectionEnd");
        if (!(off instanceof Integer) || !(selStart instanceof Integer) || !(selEnd instanceof Integer)) {
            return;
        }
        int cursor = ((Integer) off).intValue() + ((Integer) selStart).intValue();
        // 오프셋을 모르는 편집기(-1)나 선택 영역이 있으면 위치를 확신할 수 없어 건드리지 않는다.
        if (((Integer) off).intValue() < 0 || !selStart.equals(selEnd) || cursor < len) {
            return;
        }
        invokePublic(
            ic,
            INPUT_CONNECTION_CLASS,
            "setComposingRegion",
            new Class<?>[]{int.class, int.class},
            new Object[]{Integer.valueOf(cursor - len), Integer.valueOf(cursor)}
        );
    }

    static boolean applyToConnection(Object ic) {
        String comm = hangul.takeCommitted();
        String comp = hangul.composing();
        boolean hasComm = comm.length() > 0;
        boolean hasComp = comp.length() > 0;
        if (hasComm && hasComp) {
            boolean batchStarted = Boolean.TRUE.equals(
                invokePublic(ic, INPUT_CONNECTION_CLASS, "beginBatchEdit")
            );
            try {
                return commitText(ic, comm) && setComposingText(ic, comp);
            } finally {
                if (batchStarted) {
                    invokePublic(ic, INPUT_CONNECTION_CLASS, "endBatchEdit");
                }
            }
        }
        if (hasComm) {
            return commitText(ic, comm);
        }
        if (hasComp) {
            return setComposingText(ic, comp);
        }
        // 백스페이스로 조합 버퍼가 비면 빈 커밋으로 조합 스팬을 제거한다.
        return commitText(ic, "");
    }

    static void finishComposing(Object ic) {
        if (hangul.isComposing()) {
            if (ic != null) {
                invokePublic(ic, INPUT_CONNECTION_CLASS, "finishComposingText");
            }
            hangul.reset();
        }
    }

    static boolean commitText(Object ic, String text) {
        return Boolean.TRUE.equals(invokePublic(
            ic,
            INPUT_CONNECTION_CLASS,
            "commitText",
            new Class<?>[]{CharSequence.class, int.class},
            new Object[]{text, Integer.valueOf(1)}
        ));
    }

    static boolean setComposingText(Object ic, String text) {
        return Boolean.TRUE.equals(invokePublic(
            ic,
            INPUT_CONNECTION_CLASS,
            "setComposingText",
            new Class<?>[]{CharSequence.class, int.class},
            new Object[]{text, Integer.valueOf(1)}
        ));
    }

    static boolean isPasswordField(Object src) {
        Object ei = getEditorInfo(src);
        if (ei == null) {
            return false;
        }
        Field f = findPublicField(ei, EDITOR_INFO_CLASS, "inputType");
        if (f == null) {
            return false;
        }
        try {
            return isPasswordInputType(f.getInt(ei));
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean isPasswordInputType(int inputType) {
        int cls = inputType & TYPE_MASK_CLASS;
        int variation = inputType & TYPE_MASK_VARIATION;
        if (cls == TYPE_CLASS_TEXT) {
            return variation == TYPE_TEXT_VARIATION_PASSWORD
                || variation == TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variation == TYPE_TEXT_VARIATION_WEB_PASSWORD;
        }
        if (cls == TYPE_CLASS_NUMBER) {
            return variation == TYPE_NUMBER_VARIATION_PASSWORD;
        }
        return false;
    }

    static Object getEditorInfo(Object src) {
        if (src != null) {
            Object ei = invokePublic(src, IMS_CLASS, "getCurrentInputEditorInfo");
            if (ei != CALL_FAILED && ei != null) {
                return ei;
            }
            Object fieldEi = findEditorInfoField(src);
            if (fieldEi != null) {
                return fieldEi;
            }
        }
        if (lastService != null && lastService != src) {
            Object ei = invokePublic(lastService, IMS_CLASS, "getCurrentInputEditorInfo");
            if (ei != CALL_FAILED && ei != null) {
                return ei;
            }
        }
        return null;
    }

    static void rememberService(Object src) {
        if (src == null) {
            return;
        }
        if (findPublicMethod(src, IMS_CLASS, "getCurrentInputEditorInfo", NO_PARAMS) != null
                || findPublicMethod(src, CONTEXT_CLASS, "getApplicationContext", NO_PARAMS) != null) {
            lastService = src;
        }
    }

    static void showToast(Object src, String msg) {
        try {
            if (CONTEXT_CLASS == null || TOAST_CLASS == null) {
                return;
            }
            Object host =
                findPublicMethod(src, CONTEXT_CLASS, "getApplicationContext", NO_PARAMS) != null
                    ? src
                    : lastService;
            if (host == null) {
                return;
            }
            Object ctx = invokePublic(host, CONTEXT_CLASS, "getApplicationContext");
            if (ctx == CALL_FAILED || ctx == null) {
                ctx = host;
            }
            Method makeText =
                TOAST_CLASS.getMethod("makeText", CONTEXT_CLASS, CharSequence.class, int.class);
            if (lastToast != null) {
                invokePublic(lastToast, TOAST_CLASS, "cancel");
            }
            Object toast = makeText.invoke(null, ctx, msg, Integer.valueOf(0));
            if (toast != null) {
                lastToast = toast;
                invokePublic(toast, TOAST_CLASS, "show");
            }
        } catch (Throwable t) {
            log("toast E " + t);
        }
    }

    static Object getConn(Object src) {
        if (src == null) {
            return null;
        }
        Method m = findPublicMethod(src, IMS_CLASS, "getCurrentInputConnection", NO_PARAMS);
        if (m != null) {
            try {
                return m.invoke(src);
            } catch (Throwable t) {
                return null;
            }
        }
        return findConnField(src);
    }

    static Object findConnField(Object h) {
        try {
            for (Class<?> c = h.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) {
                        continue;
                    }
                    if (isInputConnectionType(f.getType())) {
                        f.setAccessible(true);
                        Object v = f.get(h);
                        if (v != null) {
                            return v;
                        }
                    }
                }
            }
            for (Class<?> c = h.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                String cn = c.getName();
                if (cn.startsWith("java.") || cn.startsWith("android.")) {
                    continue;
                }
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) {
                        continue;
                    }
                    if (f.getType() != Object.class) {
                        continue;
                    }
                    f.setAccessible(true);
                    Object v = f.get(h);
                    if (v != null && isInputConnectionType(v.getClass())) {
                        return v;
                    }
                }
            }
            for (Class<?> c = h.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                String cn = c.getName();
                if (cn.startsWith("java.") || cn.startsWith("android.")) {
                    continue;
                }
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) {
                        continue;
                    }
                    if (!f.getType().getName().contains("Render") && f.getType() != Object.class) {
                        continue;
                    }
                    f.setAccessible(true);
                    Object v = f.get(h);
                    if (v == null || !v.getClass().getName().contains("Render")) {
                        continue;
                    }
                    for (Class<?> rc = v.getClass();
                            rc != null && rc != Object.class;
                            rc = rc.getSuperclass()) {
                        for (Field g : rc.getDeclaredFields()) {
                            if (Modifier.isStatic(g.getModifiers())) {
                                continue;
                            }
                            if (isInputConnectionType(g.getType())) {
                                g.setAccessible(true);
                                Object conn = g.get(v);
                                if (conn != null) {
                                    return conn;
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable t) {
            // 반사 탐색 실패 시 무시한다.
        }
        return null;
    }

    static Object findEditorInfoField(Object h) {
        if (h == null) {
            return null;
        }
        try {
            for (Class<?> c = h.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) {
                        continue;
                    }
                    if (isEditorInfoType(f.getType())) {
                        f.setAccessible(true);
                        Object v = f.get(h);
                        if (v != null) {
                            return v;
                        }
                    }
                }
            }
            for (Class<?> c = h.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                String cn = c.getName();
                if (cn.startsWith("java.") || cn.startsWith("android.")) {
                    continue;
                }
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) {
                        continue;
                    }
                    if (f.getType() != Object.class) {
                        continue;
                    }
                    f.setAccessible(true);
                    Object v = f.get(h);
                    if (v != null && isEditorInfoType(v.getClass())) {
                        return v;
                    }
                }
            }
        } catch (Throwable t) {
            // 반사 탐색 실패 시 무시한다.
        }
        return null;
    }

    static boolean isInputConnectionType(Class<?> type) {
        if (type == null) {
            return false;
        }
        if (INPUT_CONNECTION_CLASS != null && INPUT_CONNECTION_CLASS.isAssignableFrom(type)) {
            return true;
        }
        return type.getName().endsWith("InputConnection");
    }

    static boolean isEditorInfoType(Class<?> type) {
        if (type == null) {
            return false;
        }
        if (EDITOR_INFO_CLASS != null && EDITOR_INFO_CLASS.isAssignableFrom(type)) {
            return true;
        }
        return type.getName().endsWith("EditorInfo");
    }

    // 단위 테스트에서 정적 상태를 모두 초기화하기 위한 패키지 내부 헬퍼다.
    static void resetAllForTest() {
        hangul.reset();
        koMode = true;
        lastConn = null;
        lastService = null;
        lastToast = null;
        hasLastEvent = false;
        lastEventTime = -1L;
        lastEventKeyCode = 0;
        lastEventAction = -1;
        lastEventRepeat = -1;
        lastEventSource = 0;
        lastEventResult = false;
        clearHeld();
    }

    static Class<?> tryLoadClass(String name) {
        try {
            return Class.forName(name);
        } catch (Throwable t) {
            return null;
        }
    }

    static boolean isEffectivelyPublic(Class<?> cls) {
        for (Class<?> c = cls; c != null; c = c.getEnclosingClass()) {
            if (!Modifier.isPublic(c.getModifiers())) {
                return false;
            }
        }
        return true;
    }

    static Method findPublicMethod(
        Object target,
        Class<?> preferredType,
        String name,
        Class<?>[] params
    ) {
        if (target == null || name == null) {
            return null;
        }
        Class<?>[] safeParams = params == null ? NO_PARAMS : params;
        if (preferredType != null
                && preferredType.isInstance(target)
                && isEffectivelyPublic(preferredType)) {
            Method m = lookupPublicMethod(preferredType, name, safeParams);
            if (m != null) {
                return m;
            }
        }
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            Method m = findPublicInterfaceMethod(c.getInterfaces(), name, safeParams);
            if (m != null) {
                return m;
            }
        }
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            if (!isEffectivelyPublic(c)) {
                continue;
            }
            Method m = lookupPublicMethod(c, name, safeParams);
            if (m != null) {
                return m;
            }
        }
        return null;
    }

    static Method findPublicInterfaceMethod(Class<?>[] ifaces, String name, Class<?>[] params) {
        if (ifaces == null) {
            return null;
        }
        for (Class<?> iface : ifaces) {
            if (isEffectivelyPublic(iface)) {
                Method m = lookupPublicMethod(iface, name, params);
                if (m != null) {
                    return m;
                }
            }
            Method superMatch = findPublicInterfaceMethod(iface.getInterfaces(), name, params);
            if (superMatch != null) {
                return superMatch;
            }
        }
        return null;
    }

    static Method lookupPublicMethod(Class<?> type, String name, Class<?>[] params) {
        try {
            Method m = type.getMethod(name, params);
            if (isEffectivelyPublic(m.getDeclaringClass())) {
                return m;
            }
        } catch (NoSuchMethodException e) {
            // 해당 타입에 공개 메서드가 없으면 다음 후보를 탐색한다.
        } catch (Throwable t) {
            // 접근 불가 예외는 다음 후보를 탐색한다.
        }
        return null;
    }

    static Field findPublicField(Object target, Class<?> preferredType, String name) {
        if (target == null || name == null) {
            return null;
        }
        if (preferredType != null
                && preferredType.isInstance(target)
                && isEffectivelyPublic(preferredType)) {
            Field f = lookupPublicField(preferredType, name);
            if (f != null) {
                return f;
            }
        }
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            Field f = findPublicInterfaceField(c.getInterfaces(), name);
            if (f != null) {
                return f;
            }
        }
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            if (!isEffectivelyPublic(c)) {
                continue;
            }
            Field f = lookupPublicField(c, name);
            if (f != null) {
                return f;
            }
        }
        return null;
    }

    static Field findPublicInterfaceField(Class<?>[] ifaces, String name) {
        if (ifaces == null) {
            return null;
        }
        for (Class<?> iface : ifaces) {
            if (isEffectivelyPublic(iface)) {
                Field f = lookupPublicField(iface, name);
                if (f != null) {
                    return f;
                }
            }
            Field superMatch = findPublicInterfaceField(iface.getInterfaces(), name);
            if (superMatch != null) {
                return superMatch;
            }
        }
        return null;
    }

    static Field lookupPublicField(Class<?> type, String name) {
        try {
            Field f = type.getField(name);
            if (isEffectivelyPublic(f.getDeclaringClass())) {
                return f;
            }
        } catch (NoSuchFieldException e) {
            // 해당 타입에 공개 필드가 없으면 다음 후보를 탐색한다.
        } catch (Throwable t) {
            // 접근 불가 예외는 다음 후보를 탐색한다.
        }
        return null;
    }

    static Object invokePublic(Object target, Class<?> preferredType, String name) {
        return invokePublic(target, preferredType, name, NO_PARAMS, NO_ARGS);
    }

    static Object invokePublic(
        Object target,
        Class<?> preferredType,
        String name,
        Class<?>[] params,
        Object[] args
    ) {
        if (target == null) {
            return CALL_FAILED;
        }
        Method m = findPublicMethod(target, preferredType, name, params);
        if (m == null) {
            return CALL_FAILED;
        }
        try {
            return m.invoke(target, args == null ? NO_ARGS : args);
        } catch (Throwable t) {
            return CALL_FAILED;
        }
    }

    static void log(String s) {
        System.err.println(TAG + " " + s);
    }
}
