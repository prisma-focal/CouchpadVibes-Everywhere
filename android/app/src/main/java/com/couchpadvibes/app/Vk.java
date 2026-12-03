package com.couchpadvibes.app;

import android.view.KeyEvent;

/** Windows virtual-key codes and mappings from Android key codes / characters. */
final class Vk {
    static final int BACK = 0x08, TAB = 0x09, RETURN = 0x0D, SHIFT = 0x10, CONTROL = 0x11, MENU = 0x12, PAUSE = 0x13,
            CAPITAL = 0x14, ESCAPE = 0x1B, SPACE = 0x20, PRIOR = 0x21, NEXT = 0x22, END = 0x23, HOME = 0x24,
            LEFT = 0x25, UP = 0x26, RIGHT = 0x27, DOWN = 0x28, SNAPSHOT = 0x2C, INSERT = 0x2D, DELETE = 0x2E,
            LWIN = 0x5B, APPS = 0x5D, F1 = 0x70,
            LSHIFT = 0xA0, RSHIFT = 0xA1, LCONTROL = 0xA2, RCONTROL = 0xA3, LMENU = 0xA4, RMENU = 0xA5,
            VOLUME_MUTE = 0xAD, VOLUME_DOWN = 0xAE, VOLUME_UP = 0xAF,
            MEDIA_NEXT = 0xB0, MEDIA_PREV = 0xB1, MEDIA_STOP = 0xB2, MEDIA_PLAY_PAUSE = 0xB3,
            OEM_1 = 0xBA, OEM_PLUS = 0xBB, OEM_COMMA = 0xBC, OEM_MINUS = 0xBD, OEM_PERIOD = 0xBE, OEM_2 = 0xBF,
            OEM_3 = 0xC0, OEM_4 = 0xDB, OEM_5 = 0xDC, OEM_6 = 0xDD, OEM_7 = 0xDE;

    private Vk() {}

    static boolean isModifier(int vk) {
        switch (vk) {
            case SHIFT: case CONTROL: case MENU: case LWIN:
            case LSHIFT: case RSHIFT: case LCONTROL: case RCONTROL: case LMENU: case RMENU:
                return true;
            default:
                return false;
        }
    }

    /** VK for a character on a US layout, or -1. Used only when a modifier is held (e.g. Ctrl + c). */
    static int fromChar(char c) {
        if (c >= 'a' && c <= 'z') return 'A' + (c - 'a');
        if (c >= 'A' && c <= 'Z') return c;
        if (c >= '0' && c <= '9') return c;
        switch (c) {
            case ' ': return SPACE;
            case '\n': return RETURN;
            case '\t': return TAB;
            case ';': return OEM_1;
            case '=': return OEM_PLUS;
            case ',': return OEM_COMMA;
            case '-': return OEM_MINUS;
            case '.': return OEM_PERIOD;
            case '/': return OEM_2;
            case '`': return OEM_3;
            case '[': return OEM_4;
            case '\\': return OEM_5;
            case ']': return OEM_6;
            case '\'': return OEM_7;
            default: return -1;
        }
    }

    /** VK for an Android key code, or -1. */
    static int fromKeyCode(int kc) {
        if (kc >= KeyEvent.KEYCODE_A && kc <= KeyEvent.KEYCODE_Z) return 'A' + (kc - KeyEvent.KEYCODE_A);
        if (kc >= KeyEvent.KEYCODE_0 && kc <= KeyEvent.KEYCODE_9) return '0' + (kc - KeyEvent.KEYCODE_0);
        if (kc >= KeyEvent.KEYCODE_F1 && kc <= KeyEvent.KEYCODE_F12) return F1 + (kc - KeyEvent.KEYCODE_F1);
        switch (kc) {
            case KeyEvent.KEYCODE_DEL: return BACK;
            case KeyEvent.KEYCODE_FORWARD_DEL: return DELETE;
            case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_NUMPAD_ENTER: return RETURN;
            case KeyEvent.KEYCODE_TAB: return TAB;
            case KeyEvent.KEYCODE_ESCAPE: return ESCAPE;
            case KeyEvent.KEYCODE_SPACE: return SPACE;
            case KeyEvent.KEYCODE_DPAD_LEFT: return LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return RIGHT;
            case KeyEvent.KEYCODE_DPAD_UP: return UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return DOWN;
            case KeyEvent.KEYCODE_MOVE_HOME: return HOME;
            case KeyEvent.KEYCODE_MOVE_END: return END;
            case KeyEvent.KEYCODE_PAGE_UP: return PRIOR;
            case KeyEvent.KEYCODE_PAGE_DOWN: return NEXT;
            case KeyEvent.KEYCODE_INSERT: return INSERT;
            case KeyEvent.KEYCODE_SYSRQ: return SNAPSHOT;
            case KeyEvent.KEYCODE_BREAK: return PAUSE;
            case KeyEvent.KEYCODE_CAPS_LOCK: return CAPITAL;
            case KeyEvent.KEYCODE_SEMICOLON: return OEM_1;
            case KeyEvent.KEYCODE_EQUALS: return OEM_PLUS;
            case KeyEvent.KEYCODE_COMMA: return OEM_COMMA;
            case KeyEvent.KEYCODE_MINUS: return OEM_MINUS;
            case KeyEvent.KEYCODE_PERIOD: return OEM_PERIOD;
            case KeyEvent.KEYCODE_SLASH: return OEM_2;
            case KeyEvent.KEYCODE_GRAVE: return OEM_3;
            case KeyEvent.KEYCODE_LEFT_BRACKET: return OEM_4;
            case KeyEvent.KEYCODE_BACKSLASH: return OEM_5;
            case KeyEvent.KEYCODE_RIGHT_BRACKET: return OEM_6;
            case KeyEvent.KEYCODE_APOSTROPHE: return OEM_7;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: return MEDIA_PLAY_PAUSE;
            case KeyEvent.KEYCODE_MEDIA_NEXT: return MEDIA_NEXT;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS: return MEDIA_PREV;
            default: return -1;
        }
    }

    /** True for keys that don't insert text (so the text box can't handle them itself). */
    static boolean isNonText(int kc) {
        switch (kc) {
            case KeyEvent.KEYCODE_FORWARD_DEL: case KeyEvent.KEYCODE_TAB: case KeyEvent.KEYCODE_ESCAPE:
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_MOVE_HOME: case KeyEvent.KEYCODE_MOVE_END:
            case KeyEvent.KEYCODE_PAGE_UP: case KeyEvent.KEYCODE_PAGE_DOWN: case KeyEvent.KEYCODE_INSERT:
            case KeyEvent.KEYCODE_SYSRQ: case KeyEvent.KEYCODE_BREAK: case KeyEvent.KEYCODE_CAPS_LOCK:
                return true;
            default:
                return kc >= KeyEvent.KEYCODE_F1 && kc <= KeyEvent.KEYCODE_F12;
        }
    }
}
