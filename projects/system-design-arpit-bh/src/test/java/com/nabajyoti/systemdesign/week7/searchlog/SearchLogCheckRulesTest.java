package com.nabajyoti.systemdesign.week7.searchlog;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SearchLogCheckRulesTest {

    private static SearchLogCheckRules.CheckFacts allGood() {
        return new SearchLogCheckRules.CheckFacts(
                true, true, true, true, true, true, true, true,
                2, true, true, 50, 50, true, 4);
    }

    private static boolean passed(List<SearchLogCheckRules.Result> results, int number) {
        return results.stream()
                .filter(result -> result.number() == number)
                .findFirst()
                .orElseThrow()
                .passed();
    }

    // Every invariant passes when the observed facts meet the rules.
    @Test
    void allInvariantsPassOnGoodFacts() {
        List<SearchLogCheckRules.Result> results = SearchLogCheckRules.evaluate(allGood());

        assertEquals(14, results.size());
        assertTrue(results.stream().allMatch(SearchLogCheckRules.Result::passed));
    }

    // Wrong counts and a rejected-store failure fail exactly those invariants.
    @Test
    void brokenCountsFailOnlyTheirInvariants() {
        SearchLogCheckRules.CheckFacts bad = new SearchLogCheckRules.CheckFacts(
                true, true, true, true, true, true, true, false,
                1, true, true, 50, 49, true, 3);

        List<SearchLogCheckRules.Result> results = SearchLogCheckRules.evaluate(bad);

        assertEquals(4, results.stream().filter(result -> !result.passed()).count());
        assertFalse(passed(results, 8));
        assertFalse(passed(results, 9));
        assertFalse(passed(results, 12));
        assertFalse(passed(results, 14));
        assertTrue(passed(results, 1));
    }
}
