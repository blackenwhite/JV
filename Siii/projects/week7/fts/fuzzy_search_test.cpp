#include <algorithm>
#include <cassert>
#include <iostream>
#include <vector>
#include <optional>

#include "search_engine.hpp"

bool contains_contact(const std::vector<SearchResult>& results,
                      int contact_id) {
  return std::any_of(results.begin(), results.end(),
                     [contact_id](const SearchResult& result) {
                       return result.contact_id == contact_id;
                     });
}

int main() {
    const std::vector<Contact> contacts{
        {0, "Nabajyoti Majumdar", "+1-415-555-0107", "Example Labs",
         "Software engineer"},
        {1, "John Smith", "+1-206-555-0108", "Northwind",
         "Backend developer"},
        {2, "Steven Jobs", "+1-408-555-0102", "Apple",
         "Technology entrepreneur"}
    };

    const ContactSearchEngine engine(contacts);

    const auto typo_results = engine.search_fuzzy("majumder");
    assert(contains_contact(typo_results, 0));

    assert(damerau_levenshtein_distance("jhon", "john") == 1);

    const auto short_query_results = engine.search_fuzzy("jo");
    assert(short_query_results.empty());

    const std::optional<std::string> suggestion =
        engine.suggest_correction("steev jbs");
    assert(suggestion.has_value());
    assert(*suggestion == "steven jobs");

    assert(!engine.suggest_correction("steven jobs").has_value());
    assert(!engine.suggest_correction("zzzzzzzz").has_value());

    std::cout << "Fuzzy search and spell correction tests passed\n";
}