#include "search_engine.hpp"

#include <iostream>
#include <vector>

void run_prefix_demo(const ContactSearchEngine& engine) {
    const std::vector<std::string> prefixes{"raj", "kooth"};

    for (const std::string& prefix : prefixes) {
        std::cout << "Prefix: " << prefix << '\n';

        const std::vector<SearchResult> results =
            engine.search_prefix(prefix);

        for (const SearchResult& result : results) {
            const Contact& contact = engine.contact_at(result.contact_id);
            std::cout << "  " << contact.name
                      << " (score " << result.score << ")\n";
        }
    }
}

int main()
{
    const std::vector<Contact> contacts{
        {0, "Stephen Hawking", "+1-617-555-0101", "Cambridge University",
         "Theoretical physicist"},
        {1, "Steven Jobs", "+1-408-555-0102", "Apple",
         "Technology entrepreneur"},
        {2, "Catherine Johnson", "+1-757-555-0103", "NASA",
         "Mathematician and engineer"},
        {3, "Katherine Smith", "+1-212-555-0104", "Acme",
         "Project manager"},
        {4, "Robert Martin", "+1-312-555-0105", "Clean Code Inc",
         "Also known as Bob"},
        {5, "Rajesh Koothrappali", "+1-626-555-0106", "Caltech",
         "Astrophysicist"},
        {6, "Nabajyoti Majumdar", "+1-415-555-0107", "Example Labs",
         "Software engineer"},
        {7, "John Smith", "+1-206-555-0108", "Northwind",
         "Backend developer"},
        {8, "Jane Doe", "+1-303-555-0109", "Contoso",
         "Doctor"},
        {9, "Roberta Williams", "+1-512-555-0110", "Game Studio",
         "Designer"},
        {10, "William Chen", "+1-650-555-0111", "Acme",
         "Known by friends as Bill"},
        {11, "Mary Johnson", "+1-202-555-0112", "NASA",
         "Research scientist"}};

    // for (const Contact& contact : contacts) {
    //     std::cout << contact.id << " | " << contact.name
    //               << " | " << contact.phone
    //               << " | " << contact.company
    //               << " | " << contact.notes << '\n';
    // }

    const std::vector<std::string> examples{
        "Dr. Rajesh Koothrappali (Caltech)",
        "+1-626-555-0199",
        "Nabajyoti's C++ contacts!"};

    for (const std::string &example : examples)
    {
        std::cout << example << " ->";

        for (const std::string &token : analyze(example))
        {
            std::cout << " [" << token << "]";
        }

        std::cout << '\n';
    }

    ContactSearchEngine engine(contacts);

    run_prefix_demo(engine);

    const std::vector<std::string> queries{
        "caltech",
        "jobs",
        "NASA",
        "physicist"
    };

    for (const std::string& query : queries) {
        std::cout << "Query: " << query << '\n';

        const std::vector<SearchResult> results = engine.search_exact(query);
        for (const SearchResult& result : results) {
            const Contact& contact = engine.contact_at(result.contact_id);
            std::cout << "  " << contact.name
                      << " (score " << result.score << ")\n";
        }
    }

    std::cout << "Documents containing 'nasa': "
              << engine.document_frequency("nasa") << '\n';

    return 0;
}

