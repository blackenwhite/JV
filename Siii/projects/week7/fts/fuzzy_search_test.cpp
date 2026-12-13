#include <algorithm>
#include <cassert>
#include <iostream>
#include <optional>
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
      {1, "John Smith", "+1-206-555-0108", "Northwind", "Backend developer"},
      {2, "Steven Jobs", "+1-408-555-0102", "Apple", "Technology entrepreneur"},
      {3, "Stephen Hawking", "+1-617-555-0101", "Cambridge University",
       "Theoretical physicist"}};

  ContactSearchEngine engine(contacts);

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

  const auto phonetic_results = engine.search_phonetic("stephen");
  assert(contains_contact(phonetic_results, 2));
  assert(engine.search_phonetic("jo").empty());

  const auto ranked_results = engine.search_ranked("steven");
  assert(!ranked_results.empty());
  assert(ranked_results.front().contact_id == 2);
  assert(ranked_results.front().matches.front().signal == MatchSignal::Exact);
  assert(contains_contact(ranked_results, 3));
  const auto stephen_result = std::find_if(
      ranked_results.begin(), ranked_results.end(),
      [](const SearchResult& result) { return result.contact_id == 3; });
  assert(stephen_result != ranked_results.end());
  assert(std::any_of(stephen_result->matches.begin(),
                     stephen_result->matches.end(),
                     [](const MatchExplanation& match) {
                       return match.signal == MatchSignal::Phonetic;
                     }));

  const int added_contact_id = engine.add_contact(
      {99, "New Person", "+1-555-0100", "Example Co", "New colleague"});
  assert(engine.contact_at(added_contact_id).name == "New Person");
  assert(contains_contact(engine.search_ranked("new"), added_contact_id));

  std::cout << "Contact search tests passed\n";
}