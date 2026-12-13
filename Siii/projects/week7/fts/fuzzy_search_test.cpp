#include <algorithm>
#include <cassert>
#include <iostream>
#include <vector>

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
      {1, "John Smith", "+1-206-555-0108", "Northwind", "Backend developer"}};

  const ContactSearchEngine engine(contacts);

  // One substitution: "majumder" should find "Majumdar".
  const auto typo_results = engine.search_fuzzy("majumder");
  assert(contains_contact(typo_results, 0));

  // The edit-distance function recognizes this adjacent-letter swap.
  assert(damerau_levenshtein_distance("jhon", "john") == 1);

  // A very short token should not trigger fuzzy matches.
  const auto short_query_results = engine.search_fuzzy("jo");
  assert(short_query_results.empty());

  std::cout << "Fuzzy search tests passed\n";
}