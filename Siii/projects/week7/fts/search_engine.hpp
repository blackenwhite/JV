#pragma once

#pragma once

#include <algorithm>
#include <optional>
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

struct SearchResult {
  int contact_id;
  double score;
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

class ContactSearchEngine {
 public:
  explicit ContactSearchEngine(const std::vector<Contact>& contacts)
      : contacts_(contacts) {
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

      const int max_distance = token.size() <= 2   ? 0
                               : token.size() <= 4 ? 1
                                                   : 2;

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
    std::unordered_map<int, double> scores;

    for (const std::string& term : analyze(query)) {
      const auto postings_it = inverted_index_.find(term);
      if (postings_it == inverted_index_.end()) {
        continue;
      }

      for (const Posting& posting : postings_it->second) {
        scores[posting.contact_id] += field_weight(posting.field);
      }
    }

    std::vector<SearchResult> results;
    results.reserve(scores.size());

    for (const auto& [contact_id, score] : scores) {
      results.push_back({contact_id, score});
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

  // prefix search
  std::vector<SearchResult> search_prefix(const std::string& query) const {
    std::unordered_map<int, double> scores;

    std::vector<SearchResult> ans;

    for (const std::string& prefix : analyze(query)) {
      auto term_it = std::lower_bound(vocab_.begin(), vocab_.end(), prefix);

      while (term_it != vocab_.end() && term_it->starts_with(prefix)) {
        if (*term_it != prefix) {
          const auto postings_it = inverted_index_.find(*term_it);

          if (postings_it != inverted_index_.end()) {
            for (const Posting& posting : postings_it->second) {
              scores[posting.contact_id] += field_weight(posting.field) * 0.75;
            }
          }
        }
        ++term_it;
      }
    }

    std::vector<SearchResult> results;
    results.reserve(scores.size());

    for (const auto& [contact_id, score] : scores) {
      results.push_back({contact_id, score});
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

  // phonetic search
  inline std::string phonetic_key(const std::string& token) const{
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

  std::vector<SearchResult> search_phonetic(const std::string& query) const {
  std::unordered_map<int, double> scores;

  for (const std::string& token : analyze(query)) {
    if (token.size() <= 2) {
      continue;
    }

    const std::string key = phonetic_key(token);
    const auto terms_it = phonetic_index_.find(key);
    if (terms_it == phonetic_index_.end()) {
      continue;
    }

    for (const std::string& term : terms_it->second) {
      if (term == token) {
        continue;
      }

      const auto postings_it = inverted_index_.find(term);
      if (postings_it == inverted_index_.end()) {
        continue;
      }

      for (const Posting& posting : postings_it->second) {
        scores[posting.contact_id] += field_weight(posting.field) * 0.3;
      }
    }
  }

  std::vector<SearchResult> results;
  results.reserve(scores.size());

  for (const auto& [contact_id, score] : scores) {
    results.push_back({contact_id, score});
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

  const Contact& contact_at(int contact_id) const {
    return contacts_.at(static_cast<std::size_t>(contact_id));
  }

  std::size_t document_frequency(const std::string& term) const {
    const auto it = doc_freq_.find(term);
    return it == doc_freq_.end() ? 0 : it->second;
  }

  // fuzzy search
  std::vector<SearchResult> search_fuzzy(const std::string& query) const {
    std::unordered_map<int, double> scores;

    for (const std::string& token : analyze(query)) {
      const int max_distance = token.size() <= 2   ? 0
                               : token.size() <= 4 ? 1
                                                   : 2;

      if (max_distance == 0) {
        continue;
      }

      std::unordered_map<std::string, int> overlap_counts;
      for (const std::string& gram : make_trigrams(token)) {
        const auto gram_it = trigram_index_.find(gram);
        if (gram_it == trigram_index_.end()) {
          continue;
        }

        for (const std::string& candidate : gram_it->second) {
          ++overlap_counts[candidate];
        }
      }

      const int minimum_overlap = 1;
      for (const auto& [candidate, overlap] : overlap_counts) {
        const std::size_t longer_length =
            std::max(token.size(), candidate.size());
        const std::size_t shorter_length =
            std::min(token.size(), candidate.size());

        if (longer_length - shorter_length >
            static_cast<std::size_t>(max_distance)) {
          continue;
        }

        if (overlap < minimum_overlap || candidate == token) {
          continue;
        }

        const int distance = damerau_levenshtein_distance(token, candidate);
        if (distance == 0 || distance > max_distance) {
          continue;
        }

        const auto postings_it = inverted_index_.find(candidate);
        if (postings_it == inverted_index_.end()) {
          continue;
        }

        const double signal_weight = distance == 1 ? 0.4 : 0.2;
        for (const Posting& posting : postings_it->second) {
          scores[posting.contact_id] +=
              field_weight(posting.field) * signal_weight;
        }
      }
    }

    std::vector<SearchResult> results;
    results.reserve(scores.size());

    for (const auto& [contact_id, score] : scores) {
      results.push_back({contact_id, score});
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

 private:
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

  const std::vector<Contact>& contacts_;
  std::unordered_map<std::string, std::vector<Posting>> inverted_index_;
  std::unordered_map<std::string, std::unordered_set<int>> term_contacts_;
  std::unordered_map<std::string, std::size_t> doc_freq_;
  std::vector<std::string> vocab_;
  std::unordered_map<std::string, std::vector<std::string>> trigram_index_;
  std::unordered_map<std::string, std::vector<std::string>> phonetic_index_;
};