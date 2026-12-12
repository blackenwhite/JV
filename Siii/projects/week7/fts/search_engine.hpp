#pragma once

#include <string>
#include <vector>

enum class Field {
    Name,
    Company,
    Phone,
    Notes
};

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