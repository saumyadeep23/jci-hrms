package in.gov.jci.hrms.util;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Indian-numbering (crore/lakh/thousand) amount-to-words converter - the Java replacement for the
 * Oracle {@code AMOUNT_IN_WORDS(...)} function the legacy Salary_slip.jrxml query called inline.
 * Only whole rupees and paise are considered; a null/negative amount renders as "Rupees Zero Only".
 */
public final class AmountInWordsConverter {

    private static final String[] ONES = {"", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine",
            "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen"};
    private static final String[] TENS = {"", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"};

    private AmountInWordsConverter() {
    }

    public static String toWords(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            return "Rupees Zero Only";
        }
        BigDecimal rounded = amount.setScale(2, RoundingMode.HALF_UP);
        long rupees = rounded.longValue();
        int paise = rounded.subtract(BigDecimal.valueOf(rupees)).movePointRight(2).setScale(0, RoundingMode.HALF_UP).intValue();

        StringBuilder words = new StringBuilder("Rupees ").append(convertWhole(rupees));
        if (paise > 0) {
            words.append(" and ").append(convertBelowThousand(paise)).append(" Paise");
        }
        return words.append(" Only").toString();
    }

    private static String convertWhole(long number) {
        if (number == 0) {
            return "Zero";
        }
        long crore = number / 1_00_00_000L;
        number %= 1_00_00_000L;
        long lakh = number / 1_00_000L;
        number %= 1_00_000L;
        long thousand = number / 1000L;
        number %= 1000L;

        StringBuilder result = new StringBuilder();
        if (crore > 0) {
            result.append(convertBelowThousand((int) crore)).append(" Crore ");
        }
        if (lakh > 0) {
            result.append(convertBelowThousand((int) lakh)).append(" Lakh ");
        }
        if (thousand > 0) {
            result.append(convertBelowThousand((int) thousand)).append(" Thousand ");
        }
        if (number > 0) {
            result.append(convertBelowThousand((int) number));
        }
        return result.toString().trim();
    }

    private static String convertBelowThousand(int number) {
        StringBuilder result = new StringBuilder();
        if (number >= 100) {
            result.append(ONES[number / 100]).append(" Hundred ");
            number %= 100;
        }
        if (number >= 20) {
            result.append(TENS[number / 10]).append(' ');
            number %= 10;
        }
        if (number > 0) {
            result.append(ONES[number]).append(' ');
        }
        return result.toString().trim();
    }
}
