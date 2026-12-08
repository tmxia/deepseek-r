package com.codewaves.codehighlight.languages;

import com.codewaves.codehighlight.core.Keyword;
import com.codewaves.codehighlight.core.Language;
import com.codewaves.codehighlight.core.Mode;

/**
 * Kotlin grammar, modeled on the Java/Python definitions shipped with this engine.
 */
public class KotlinLanguage implements LanguageBuilder {
   private static String[] ALIASES = { "kt", "kts" };
   private static String KEYWORDS =
         "val var fun class interface object data sealed enum typealias import package return if else for while "
               + "when break continue try catch finally throw this super is as in not and or init constructor "
               + "companion override private public internal protected open abstract final const lateinit "
               + "suspend vararg out by get set field property";
   private static String LITERALS = "null true false";

   @Override
   public Language build() {
      final Mode NUMBER = new Mode()
            .className("number")
            .begin(Mode.C_NUMBER_RE + "[lLfF]?")
            .relevance(0);

      final Mode PARAMS = new Mode()
            .className("params")
            .begin("\\(")
            .end("\\)")
            .contains(new Mode[] {
                  Mode.SELF, Mode.APOS_STRING_MODE, Mode.QUOTE_STRING_MODE, NUMBER, Mode.C_LINE_COMMENT_MODE
            });

      final Mode FUNCTION = new Mode()
            .className("function")
            .beginKeywords(new Keyword[] { new Keyword("keyword", "fun") })
            .end("[{=]")
            .illegal("[${;\\n,]")
            .contains(new Mode[] { Mode.UNDERSCORE_TITLE_MODE, PARAMS });

      final Mode CLASS = new Mode()
            .className("class")
            .beginKeywords(new Keyword[] { new Keyword("keyword", "class interface object") })
            .end("[{;=]")
            .illegal("[${\"\\[\\]=]")
            .contains(new Mode[] { Mode.UNDERSCORE_TITLE_MODE, PARAMS });

      return (Language) new Language()
            .aliases(ALIASES)
            .keywords(new Keyword[] {
                  new Keyword("keyword", KEYWORDS),
                  new Keyword("literal", LITERALS)
            })
            .illegal("<\\/")
            .contains(new Mode[] {
                  Mode.C_LINE_COMMENT_MODE,
                  Mode.C_BLOCK_COMMENT_MODE,
                  Mode.QUOTE_STRING_MODE,
                  Mode.APOS_STRING_MODE,
                  NUMBER,
                  FUNCTION,
                  CLASS,
                  new Mode().className("meta").begin("@[A-Za-z_]+")
            });
   }
}
