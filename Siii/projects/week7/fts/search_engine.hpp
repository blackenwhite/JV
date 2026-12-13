#pragma once

#include <algorithm>
#include <functional>
#include <optional>
#include <stdexcept>
#include <string>
#include <unordered_map>
#include <unordered_set>
#include <utility>
#include <vector>

enum class Field { Name, Company, Phone, Notes };

struct Contact {
  int id;
  std::string name;
  std::string phone;
  std::string company;
  std::string notes;
};

inline std::vector<std::string> analyze(const std::string& text) {
  std::vector<std::string> tokens;
  std::string token;

  for (unsigned char ch : text) {
    if (ch >= 'A' && ch <= 'Z') {
      token.push_back(static_cast<char>(ch - 'A' + 'a'));
    } else if ((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9')) {
      token.push_back(static_cast<char>(ch));
    } else if (!token.empty()) {
      tokens.push_back(token);
      token.clear();
    }
  }

  if (!token.empty()) {
    tokens.push_back(token);
  }

  return tokens;
}

// make trigrams
inline std::vector<std::string> make_trigrams(const std::string& term) {
  const std::string padded = "^" + term + "$";
  std::vector<std::string> grams;

  if (padded.size() < 3) {
    return grams;
  }

  for (std::size_t i = 0; i + 3 <= padded.size(); i++) {
    grams.push_back(padded.substr(i, 3));
  }

  return grams;
}

inline int max_fuzzy_distance(const std::string& token) {
  if (token.size() <= 2) {
    return 0;
  }
  return token.size() <= 4 ? 1 : 2;
}

// edit distance
inline int damerau_levenshtein_distance(const std::string& left,
                                        const std::string& right) {
  const std::size_t rows = left.size() + 1;
  const std::size_t columns = right.size() + 1;
  std::vector<std::vector<int>> distance(rows, std::vector<int>(columns, 0));

  for (std::size_t i = 0; i < rows; ++i) {
    distance[i][0] = static_cast<int>(i);
  }

  for (std::size_t j = 0; j < columns; ++j) {
    distance[0][j] = static_cast<int>(j);
  }

  for (std::size_t i = 1; i < rows; ++i) {
    for (std::size_t j = 1; j < columns; ++j) {
      const int substitution_cost = left[i - 1] == right[j - 1] ? 0 : 1;

      distance[i][j] = std::min({distance[i - 1][j] + 1, distance[i][j - 1] + 1,
                                 distance[i - 1][j - 1] + substitution_cost});

      if (i > 1 && j > 1 && left[i - 1] == right[j - 2] &&
          left[i - 2] == right[j - 1]) {
        distance[i][j] = std::min(distance[i][j], distance[i - 2][j - 2] + 1);
      }
    }
  }

  return distance.back().back();
}

struct Posting {
  int contact_id;
  Field field;
};

enum class MatchSignal {
  Exact,
  Prefix,
  Phonetic,
  FuzzyDistance1,
  FuzzyDistance2
};

struct MatchExplanation {
  int contact_id;
  std::string query_token;
  std::string matched_term;
  Field field;
  MatchSignal signal;
  int edit_distance;
  double score;
};

struct SearchResult {
  int contact_id;
  double score;
  std::vector<MatchExplanation> matches{};
};

inline double field_weight(Field field) {
  switch (field) {
    case Field::Name:
      return 2.0;
    case Field::Company:
      return 1.5;
    case Field::Phone:
      return 1.2;
    case Field::Notes:
      return 1.0;
  }

  return 0.0;
}

inline double signal_weight(MatchSignal signal) {
  switch (signal) {
    case MatchSignal::Exact:
      return 1.0;
    case MatchSignal::Prefix:
      return 0.75;
    case MatchSignal::Phonetic:
      return 0.5;
    case MatchSignal::FuzzyDistance1:
      return 0.4;
    case MatchSignal::FuzzyDistance2:
      return 0.2;
  }

  return 0.0;
}

inline const char* signal_name(MatchSignal signal) {
  switch (signal) {
    case MatchSignal::Exact:
      return "exact";
    case MatchSignal::Prefix:
      return "prefix";
    case MatchSignal::Phonetic:
      return "phonetic";
    case MatchSignal::FuzzyDistance1:
      return "fuzzy-d1";
    case MatchSignal::FuzzyDistance2:
      return "fuzzy-d2";
  }

  return "unknown";
}

inline const char* field_name(Field field) {
  switch (field) {
    case Field::Name:
      return "name";
    case Field::Company:
      return "company";
    case Field::Phone:
      return "phone";
    case Field::Notes:
      return "notes";
  }

  return "unknown";
}

class ContactSearchEngine {
 public:
  explicit ContactSearchEngine(const std::vector<Contact>& contacts)
      : contacts_(contacts) {
    rebuild_indexes();
  }

  int add_contact(Contact contact) {
    contact.id = next_contact_id();
    contacts_.push_back(std::move(contact));
    rebuild_indexes();
    return contacts_.back().id;
  }

  std::optional<std::string> suggest_correction(
      const std::string& query) const {
    const std::vector<std::string> query_tokens = analyze(query);
    if (query_tokens.empty()) {
      return std::nullopt;
    }

    std::vector<std::string> corrected_tokens;
    corrected_tokens.reserve(query_tokens.size());
    bool changed = false;

    for (const std::string& token : query_tokens) {
      const auto exact_it =
          std::lower_bound(vocab_.begin(), vocab_.end(), token);

      if (exact_it != vocab_.end() && *exact_it == token) {
        corrected_tokens.push_back(token);
        continue;
      }

      const int max_distance = max_fuzzy_distance(token);

      std::string best_candidate;
      int best_distance = max_distance + 1;
      std::size_t best_frequency = 0;

      for (const std::string& candidate : vocab_) {
        const std::size_t longer_length =
            std::max(token.size(), candidate.size());
        const std::size_t shorter_length =
            std::min(token.size(), candidate.size());

        if (longer_length - shorter_length >
            static_cast<std::size_t>(max_distance)) {
          continue;
        }

        const int distance = damerau_levenshtein_distance(token, candidate);
        if (distance == 0 || distance > max_distance) {
          continue;
        }

        const std::size_t frequency = document_frequency(candidate);
        if (distance < best_distance ||
            (distance == best_distance && frequency > best_frequency)) {
          best_candidate = candidate;
          best_distance = distance;
          best_frequency = frequency;
        }
      }

      if (best_candidate.empty()) {
        return std::nullopt;
      }

      corrected_tokens.push_back(best_candidate);
      changed = true;
    }

    if (!changed) {
      return std::nullopt;
    }

    std::string suggestion;
    for (const std::string& token : corrected_tokens) {
      if (!suggestion.empty()) {
        suggestion.push_back(' ');
      }
      suggestion += token;
    }

    return suggestion;
  }

  std::vector<SearchResult> search_exact(const std::string& query) const {
    return search_matching(query, MatchSignal::Exact);
  }

  std::vector<SearchResult> search_ranked(const std::string& query) const {
    return search_matching(query, std::nullopt);
  }

  std::vector<SearchResult> search_prefix(const std::string& query) const {
    return search_matching(query, MatchSignal::Prefix);
  }

  std::vector<SearchResult> search_phonetic(const std::string& query) const {
    return search_matching(query, MatchSignal::Phonetic);
  }

  const Contact& contact_at(int contact_id) const {
    const auto contact_it = std::find_if(contacts_.begin(), contacts_.end(),
                                         [contact_id](const Contact& contact) {
                                           return contact.id == contact_id;
                                         });
    if (contact_it == contacts_.end()) {
      throw std::out_of_range("Unknown contact id");
    }

    return *contact_it;
  }

  std::size_t document_frequency(const std::string& term) const {
    const auto it = doc_freq_.find(term);
    return it == doc_freq_.end() ? 0 : it->second;
  }

  std::vector<SearchResult> search_fuzzy(const std::string& query) const {
    return search_matching(query, std::nullopt, true);
  }

 private:
  std::string phonetic_key(const std::string& token) const {
    std::string key;
    key.reserve(token.size());

    for (std::size_t i = 0; i < token.size(); ++i) {
      char ch = token[i];

      if (i == 0 && ch == 'k' && i + 1 < token.size() && token[i + 1] == 'n') {
        continue;
      }

      if (ch == 'p' && i + 1 < token.size() && token[i + 1] == 'h') {
        ch = 'f';
        ++i;
      } else if (ch == 'c' && i + 1 < token.size() && token[i + 1] == 'k') {
        ch = 'k';
        ++i;
      } else if (ch == 'c' && i + 1 < token.size() &&
                 (token[i + 1] == 'e' || token[i + 1] == 'i' ||
                  token[i + 1] == 'y')) {
        ch = 's';
      } else if (ch == 'c') {
        ch = 'k';
      } else if (ch == 'v') {
        ch = 'f';
      }

      const bool is_vowel =
          ch == 'a' || ch == 'e' || ch == 'i' || ch == 'o' || ch == 'u';
      if (is_vowel && !key.empty()) {
        continue;
      }
      if (!key.empty() && key.back() == ch) {
        continue;
      }

      key.push_back(ch);
    }

    return key;
  }

  struct MatchKey {
    std::string query_token;
    int contact_id;
    Field field;

    bool operator==(const MatchKey&) const = default;
  };

  struct MatchKeyHash {
    std::size_t operator()(const MatchKey& key) const noexcept {
      std::size_t seed = std::hash<std::string>{}(key.query_token);
      seed ^= std::hash<int>{}(key.contact_id) + 0x9e3779b9 + (seed << 6) +
              (seed >> 2);
      seed ^= std::hash<int>{}(static_cast<int>(key.field)) + 0x9e3779b9 +
              (seed << 6) + (seed >> 2);
      return seed;
    }
  };

  std::vector<SearchResult> search_matching(
      const std::string& query, std::optional<MatchSignal> signal_filter,
      bool fuzzy_only = false) const {
    std::unordered_map<MatchKey, MatchExplanation, MatchKeyHash> best_matches;

    const auto accepts_signal = [&signal_filter](MatchSignal signal) {
      return !signal_filter.has_value() || *signal_filter == signal;
    };

    const auto consider_term = [&](const std::string& token,
                                   const std::string& term, MatchSignal signal,
                                   int edit_distance) {
      if (!accepts_signal(signal)) {
        return;
      }

      const auto postings_it = inverted_index_.find(term);
      if (postings_it == inverted_index_.end()) {
        return;
      }

      for (const Posting& posting : postings_it->second) {
        MatchExplanation match{
            posting.contact_id,
            token,
            term,
            posting.field,
            signal,
            edit_distance,
            field_weight(posting.field) * signal_weight(signal)};
        const MatchKey key{token, posting.contact_id, posting.field};
        const auto existing = best_matches.find(key);
        if (existing == best_matches.end() ||
            match.score > existing->second.score) {
          best_matches.insert_or_assign(key, std::move(match));
        }
      }
    };

    for (const std::string& token : analyze(query)) {
      if (!fuzzy_only && accepts_signal(MatchSignal::Exact) &&
          inverted_index_.contains(token)) {
        consider_term(token, token, MatchSignal::Exact, 0);
      }

      if (!fuzzy_only && accepts_signal(MatchSignal::Prefix)) {
        auto term_it = std::lower_bound(vocab_.begin(), vocab_.end(), token);
        while (term_it != vocab_.end() && term_it->starts_with(token)) {
          if (*term_it != token) {
            consider_term(token, *term_it, MatchSignal::Prefix, 0);
          }
          ++term_it;
        }
      }

      if (!fuzzy_only && token.size() > 2 &&
          accepts_signal(MatchSignal::Phonetic)) {
        const auto phonetic_it = phonetic_index_.find(phonetic_key(token));
        if (phonetic_it != phonetic_index_.end()) {
          for (const std::string& term : phonetic_it->second) {
            if (term != token) {
              consider_term(token, term, MatchSignal::Phonetic, 0);
            }
          }
        }
      }

      const int max_distance = max_fuzzy_distance(token);
      const bool wants_fuzzy = fuzzy_only || !signal_filter.has_value() ||
                               *signal_filter == MatchSignal::FuzzyDistance1 ||
                               *signal_filter == MatchSignal::FuzzyDistance2;
      if (!wants_fuzzy || max_distance == 0) {
        continue;
      }

      std::unordered_set<std::string> candidates;
      for (const std::string& gram : make_trigrams(token)) {
        const auto gram_it = trigram_index_.find(gram);
        if (gram_it != trigram_index_.end()) {
          candidates.insert(gram_it->second.begin(), gram_it->second.end());
        }
      }

      for (const std::string& candidate : candidates) {
        if (candidate == token) {
          continue;
        }

        const std::size_t longer_length =
            std::max(token.size(), candidate.size());
        const std::size_t shorter_length =
            std::min(token.size(), candidate.size());
        if (longer_length - shorter_length >
            static_cast<std::size_t>(max_distance)) {
          continue;
        }

        const int distance = damerau_levenshtein_distance(token, candidate);
        if (distance == 1) {
          consider_term(token, candidate, MatchSignal::FuzzyDistance1, 1);
        } else if (distance == 2 && max_distance >= 2) {
          consider_term(token, candidate, MatchSignal::FuzzyDistance2, 2);
        }
      }
    }

    std::unordered_map<int, SearchResult> results_by_contact;
    for (const auto& [key, match] : best_matches) {
      (void)key;
      auto [result_it, inserted] = results_by_contact.try_emplace(
          match.contact_id, SearchResult{match.contact_id, 0.0, {}});
      (void)inserted;
      result_it->second.score += match.score;
      result_it->second.matches.push_back(match);
    }

    std::vector<SearchResult> results;
    results.reserve(results_by_contact.size());
    for (auto& [contact_id, result] : results_by_contact) {
      (void)contact_id;
      std::sort(
          result.matches.begin(), result.matches.end(),
          [](const MatchExplanation& left, const MatchExplanation& right) {
            if (left.query_token != right.query_token) {
              return left.query_token < right.query_token;
            }
            if (left.field != right.field) {
              return static_cast<int>(left.field) <
                     static_cast<int>(right.field);
            }
            if (left.signal != right.signal) {
              return signal_weight(left.signal) > signal_weight(right.signal);
            }
            return left.matched_term < right.matched_term;
          });
      results.push_back(std::move(result));
    }

    std::sort(results.begin(), results.end(),
              [](const SearchResult& left, const SearchResult& right) {
                if (left.score != right.score) {
                  return left.score > right.score;
                }
                return left.contact_id < right.contact_id;
              });
    return results;
  }

  void rebuild_indexes() {
    inverted_index_.clear();
    term_contacts_.clear();
    doc_freq_.clear();
    vocab_.clear();
    trigram_index_.clear();
    phonetic_index_.clear();

    for (const Contact& contact : contacts_) {
      index_field(contact, Field::Name, contact.name);
      index_field(contact, Field::Company, contact.company);
      index_field(contact, Field::Phone, contact.phone);
      index_field(contact, Field::Notes, contact.notes);
    }

    for (const auto& [term, contact_ids] : term_contacts_) {
      doc_freq_[term] = contact_ids.size();
      vocab_.push_back(term);
    }

    std::sort(vocab_.begin(), vocab_.end());
    for (const std::string& term : vocab_) {
      for (const std::string& gram : make_trigrams(term)) {
        trigram_index_[gram].push_back(term);
      }

      const std::string key = phonetic_key(term);
      if (!key.empty()) {
        phonetic_index_[key].push_back(term);
      }
    }
  }

  int next_contact_id() const {
    int next_id = 0;
    for (const Contact& contact : contacts_) {
      if (contact.id >= next_id) {
        next_id = contact.id + 1;
      }
    }
    return next_id;
  }

  void index_field(const Contact& contact, Field field,
                   const std::string& text) {
    std::unordered_set<std::string> unique_terms;

    for (const std::string& term : analyze(text)) {
      if (unique_terms.insert(term).second) {
        inverted_index_[term].push_back({contact.id, field});
        term_contacts_[term].insert(contact.id);
      }
    }
  }

  std::vector<Contact> contacts_;
  std::unordered_map<std::string, std::vector<Posting>> inverted_index_;
  std::unordered_map<std::string, std::unordered_set<int>> term_contacts_;
  std::unordered_map<std::string, std::size_t> doc_freq_;
  std::vector<std::string> vocab_;
  std::unordered_map<std::string, std::vector<std::string>> trigram_index_;
  std::unordered_map<std::string, std::vector<std::string>> phonetic_index_;
};