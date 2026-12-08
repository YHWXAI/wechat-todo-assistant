package com.wechattodo.assistant;

final class SpokenNumber {
    private SpokenNumber() {}

    static int number(String value) {
        if (value.matches("[0-9]+")) {
            return Integer.parseInt(value);
        }
        int ten = value.indexOf('十');
        if (ten >= 0 && value.length() <= 3 && ten <= 1 && value.length() - ten <= 2) {
            int tens = ten == 0 ? 1 : digit(value.charAt(0));
            int ones = ten + 1 == value.length() ? 0 : digit(value.charAt(ten + 1));
            return tens * 10 + ones;
        }
        if (value.length() == 2 && (value.charAt(0) == '零' || value.charAt(0) == '〇')) {
            return digit(value.charAt(1));
        }
        if (value.length() == 1) {
            return digit(value.charAt(0));
        }
        throw new NumberFormatException();
    }

    private static int digit(char value) {
        int digit = "零一二三四五六七八九".indexOf(value);
        if (value == '两') return 2;
        if (value == '〇') return 0;
        if (digit < 0) throw new NumberFormatException();
        return digit;
    }
}
