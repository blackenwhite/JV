#pragma once

#pragma once

#include <algorithm>
#include <string>
#include <unordered_map>
#include <unordered_set>
#include <utility>
#include <vector>

enum class Field
{
    Name,
    Company,
    Phone,
    Notes
};

struct Contact
{
    int id;
    std::string name;
    std::string phone;
    std::string company;
    std::string notes;
};

inline std::vector<std::string> analyze(const std::string &text)
{
    std::vector<std::string> tokens;
    std::string token;

    for (unsigned char ch : text)
    {
        if (ch >= 'A' && ch <= 'Z')
        {
            token.push_back(static_cast<char>(ch - 'A' + 'a'));
        }
        else if ((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9'))
        {
            token.push_back(static_cast<char>(ch));
        }
        else if (!token.empty())
        {
            tokens.push_back(token);
            token.clear();
        }
    }

    if (!token.empty())
    {
        tokens.push_back(token);
    }

    return tokens;
}

struct Posting
{
    int contact_id;
    Field field;
};

struct SearchResult
{
    int contact_id;
    double score;
};

inline double field_weight(Field field)
{
    switch (field)
    {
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

class ContactSearchEngine
{
public:
    explicit ContactSearchEngine(const std::vector<Contact> &contacts)
        : contacts_(contacts)
    {
        for (const Contact &contact : contacts_)
        {
            index_field(contact, Field::Name, contact.name);
            index_field(contact, Field::Company, contact.company);
            index_field(contact, Field::Phone, contact.phone);
            index_field(contact, Field::Notes, contact.notes);
        }

        for (const auto &[term, contact_ids] : term_contacts_)
        {
            doc_freq_[term] = contact_ids.size();
            vocab_.push_back(term);
        }

        std::sort(vocab_.begin(), vocab_.end());
    }

    std::vector<SearchResult> search_exact(const std::string &query) const
    {
        std::unordered_map<int, double> scores;

        for (const std::string &term : analyze(query))
        {
            const auto postings_it = inverted_index_.find(term);
            if (postings_it == inverted_index_.end())
            {
                continue;
            }

            for (const Posting &posting : postings_it->second)
            {
                scores[posting.contact_id] += field_weight(posting.field);
            }
        }

        std::vector<SearchResult> results;
        results.reserve(scores.size());

        for (const auto &[contact_id, score] : scores)
        {
            results.push_back({contact_id, score});
        }

        std::sort(results.begin(), results.end(),
                  [](const SearchResult &left, const SearchResult &right)
                  {
                      if (left.score != right.score)
                      {
                          return left.score > right.score;
                      }
                      return left.contact_id < right.contact_id;
                  });

        return results;
    }

    // prefix search
    std::vector<SearchResult> search_prefix(const std::string &query) const
    {
        std::unordered_map<int, double> scores;

        std::vector<SearchResult> ans;

        for (const std::string &prefix : analyze(query))
        {
            auto term_it = std::lower_bound(vocab_.begin(), vocab_.end(), prefix);

            while (term_it != vocab_.end() && term_it->starts_with(prefix))
            {
                if (*term_it != prefix)
                {
                    const auto postings_it = inverted_index_.find(*term_it);

                    if (postings_it != inverted_index_.end())
                    {
                        for (const Posting &posting : postings_it->second)
                        {
                            scores[posting.contact_id] += field_weight(posting.field) * 0.75;
                        }
                    }
                }
                ++term_it;
            }
        }

        std::vector<SearchResult> results;
        results.reserve(scores.size());

        for (const auto &[contact_id, score] : scores)
        {
            results.push_back({contact_id, score});
        }

        std::sort(results.begin(), results.end(),
                  [](const SearchResult &left, const SearchResult &right)
                  {
                      if (left.score != right.score)
                      {
                          return left.score > right.score;
                      }
                      return left.contact_id < right.contact_id;
                  });

        return results;
    }

    const Contact &contact_at(int contact_id) const
    {
        return contacts_.at(static_cast<std::size_t>(contact_id));
    }

    std::size_t document_frequency(const std::string &term) const
    {
        const auto it = doc_freq_.find(term);
        return it == doc_freq_.end() ? 0 : it->second;
    }

private:
    void index_field(const Contact &contact, Field field,
                     const std::string &text)
    {
        std::unordered_set<std::string> unique_terms;

        for (const std::string &term : analyze(text))
        {
            if (unique_terms.insert(term).second)
            {
                inverted_index_[term].push_back({contact.id, field});
                term_contacts_[term].insert(contact.id);
            }
        }
    }

    const std::vector<Contact> &contacts_;
    std::unordered_map<std::string, std::vector<Posting>> inverted_index_;
    std::unordered_map<std::string, std::unordered_set<int>> term_contacts_;
    std::unordered_map<std::string, std::size_t> doc_freq_;
    std::vector<std::string> vocab_;
};