#include <iostream>
#include <optional>
#include <string>
#include <vector>

#include "search_engine.hpp"

std::string trim(const std::string& text) {
  const std::size_t first = text.find_first_not_of(" \t");
  if (first == std::string::npos) {
    return "";
  }

  const std::size_t last = text.find_last_not_of(" \t");
  return text.substr(first, last - first + 1);
}

std::vector<std::string> split_contact_fields(const std::string& text) {
  std::vector<std::string> fields;
  std::size_t field_start = 0;

  while (true) {
    const std::size_t separator = text.find('|', field_start);
    if (separator == std::string::npos) {
      fields.push_back(trim(text.substr(field_start)));
      break;
    }

    fields.push_back(trim(text.substr(field_start, separator - field_start)));
    field_start = separator + 1;
  }

  return fields;
}

std::optional<Contact> parse_contact(const std::string& text) {
  const std::vector<std::string> fields = split_contact_fields(text);
  if (fields.size() != 4 || fields[0].empty()) {
    return std::nullopt;
  }

  return Contact{0, fields[0], fields[1], fields[2], fields[3]};
}

int main() {
  const std::vector<Contact> contacts{
      {0, "Stephen Hawking", "+1-617-555-0101", "Cambridge University",
       "Theoretical physicist"},
      {1, "Steven Jobs", "+1-408-555-0102", "Apple", "Technology entrepreneur"},
      {2, "Catherine Johnson", "+1-757-555-0103", "NASA",
       "Mathematician and engineer"},
      {3, "Katherine Smith", "+1-212-555-0104", "Acme", "Project manager"},
      {4, "Robert Martin", "+1-312-555-0105", "Clean Code Inc",
       "Also known as Bob"},
      {5, "Rajesh Koothrappali", "+1-626-555-0106", "Caltech",
       "Astrophysicist"},
      {6, "Nabajyoti Majumdar", "+1-415-555-0107", "Example Labs",
       "Software engineer"},
      {7, "John Smith", "+1-206-555-0108", "Northwind", "Backend developer"},
      {8, "Jane Doe", "+1-303-555-0109", "Contoso", "Doctor"},
      {9, "Roberta Williams", "+1-512-555-0110", "Game Studio", "Designer"},
      {10, "William Chen", "+1-650-555-0111", "Acme",
       "Known by friends as Bill"},
      {11, "Mary Johnson", "+1-202-555-0112", "NASA", "Research scientist"}};

  ContactSearchEngine engine(contacts);
  std::cout << "Search contacts, or use :add name | phone | company | notes. "
               "Use :quit to exit.\n";

  std::string line;
  while (true) {
    std::cout << "contacts> ";
    if (!std::getline(std::cin, line) || line == ":quit") {
      break;
    }

    if (line.starts_with(":add ")) {
      const std::optional<Contact> contact = parse_contact(line.substr(5));
      if (!contact.has_value()) {
        std::cout << "Format: :add name | phone | company | notes\n";
        continue;
      }

      const int contact_id = engine.add_contact(*contact);
      std::cout << "Added contact " << contact_id << ": " << contact->name
                << '\n';
      continue;
    }

    const std::vector<SearchResult> results = engine.search_ranked(line);
    if (results.empty()) {
      std::cout << "No matches.\n";
      const std::optional<std::string> correction =
          engine.suggest_correction(line);
      if (correction.has_value()) {
        std::cout << "Did you mean: " << *correction << "?\n";
      }
      continue;
    }

    for (const SearchResult& result : results) {
      const Contact& contact = engine.contact_at(result.contact_id);
      std::cout << contact.name << " (score " << result.score << ")\n";

      for (const MatchExplanation& match : result.matches) {
        std::cout << "  [" << signal_name(match.signal) << ": "
                  << match.query_token << " -> " << match.matched_term
                  << ", field=" << field_name(match.field)
                  << ", score=" << match.score << "]\n";
      }
    }
  }

  return 0;
}
