package com.nabajyoti.systemdesign.week7.searchlog;

import java.util.List;

public final class SearchLogCheckRules {
    public record CheckFacts(
            boolean successStoredAndReadable,
            boolean storedFactsMatchRequest,
            boolean blankQueryStoredEmptyWithZeroResults,
            boolean quotedTextStoredUnchanged,
            boolean clientAddressRuleHeld,
            boolean emptyHeadersStoredAsEmptyFields,
            boolean acceptedStatusAndLatencyHeld,
            boolean failedStoreReturned503WithoutCountGrowth,
            int documentsFromTwoIdenticalSearches,
            boolean mappingBeforeFirstDocument,
            boolean setupRanTwiceWithoutRecreation,
            int burstRequests,
            int burstDocumentsAdded,
            boolean demoIndexUntouched,
            int aggregationsPresent) {
    }

    public record Result(int number, String name, boolean passed) {
    }

    private SearchLogCheckRules() {
    }

    public static List<Result> evaluate(CheckFacts facts) {
        return List.of(
                new Result(1, "Stored on success", facts.successStoredAndReadable()),
                new Result(2, "Same facts", facts.storedFactsMatchRequest()),
                new Result(3, "Blank query", facts.blankQueryStoredEmptyWithZeroResults()),
                new Result(4, "Text survives JSON", facts.quotedTextStoredUnchanged()),
                new Result(5, "Client address", facts.clientAddressRuleHeld()),
                new Result(6, "Empty headers stay fields", facts.emptyHeadersStoredAsEmptyFields()),
                new Result(7, "Status and latency", facts.acceptedStatusAndLatencyHeld()),
                new Result(8, "Failed store", facts.failedStoreReturned503WithoutCountGrowth()),
                new Result(9, "Two searches, two logs", facts.documentsFromTwoIdenticalSearches() == 2),
                new Result(10, "Mapping first", facts.mappingBeforeFirstDocument()),
                new Result(11, "Setup can run twice", facts.setupRanTwiceWithoutRecreation()),
                new Result(12, "Burst count",
                        facts.burstRequests() == 50 && facts.burstDocumentsAdded() == facts.burstRequests()),
                new Result(13, "Indexes stay apart", facts.demoIndexUntouched()),
                new Result(14, "Charts have a query behind them", facts.aggregationsPresent() == 4));
    }
}
