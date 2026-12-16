package com.codewaves.codehighlight.core;

/**
 * @author Sayi
 */
public final class Regex {

    public static String either(String[] words) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < words.length; i++) {
            if (i > 0) sb.append("|");
            sb.append("(").append(words[i]).append(")");
        }
        return sb.toString();
    }

}
