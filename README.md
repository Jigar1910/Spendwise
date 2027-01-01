<p align="center">
  <img src="spendwise_banner.png" alt="Spendwise: your money, your control">
</p>

# Spendwise

**A privacy-first personal finance app for Android that finds payments in bank messages, so you don't have to type them.**

Managing money as a student isn't always easy. Food, travel, online payments and shared expenses add up quickly. Often the real problem isn't how much we spend, but not knowing where it went.

Many expense apps expect you to enter every payment yourself. Spendwise finds the payment in your bank message, asks a simple **Yes or No**, and does the rest.

## Features

### Track
- Finds payments in bank SMS messages, on the phone itself
- Yes and No buttons right in the notification
- Expenses and income added by hand, paid online or in cash
- Suggests a category and remembers your choices

### Plan
- Monthly budget with a daily limit and warnings
- Savings goals

### Understand
- Monthly report card, compared with the month before
- Charts and weekly summaries
- Night summary of the day's spending

### Share
- **AI Split:** describe a trip in your own words, and the app works out who owes whom
- **Udhaar:** money lent and borrowed, with reminders to send

### Personalise
- Six colour themes, each in light and dark
- Home screen widget
- Online backup with Google login
- Statements as PDF or CSV

## Privacy and security

| Risk | How Spendwise handles it |
|---|---|
| Bank messages leaking | They are read on the phone and never uploaded |
| Private numbers being stored | Balances, account numbers and reference numbers are hidden before saving |
| Fake payment messages | Ordinary phone numbers are ignored, and unknown senders get a warning |
| Someone picking up the phone | App lock uses the phone's own fingerprint, face or PIN |
| Someone guessing the PIN | It is stored as a salted hash, and wrong tries are limited |
| One user reading another's backup | Firestore rules allow only the logged-in owner |
| Mistakes by the AI | Its answer is checked, and the app does the calculation itself |

The app also went through an AI-assisted source code review. It has not had an independent security audit.

## How it works

```mermaid
flowchart TD
    SMS[Bank message] --> Parser[Payment reader on the phone]
    Parser --> Ask{Yes or No}
    Ask -->|Yes| DB[(Room database)]
    Manual[Added by hand] --> DB
    DB --> Screens[Budget, charts and report card]
    DB -.->|only after Google login| Cloud[(Cloud Firestore backup)]
    Story[Trip described by the user] --> Gemini[Gemini reads the story]
    Gemini --> Maths[The app checks it and calculates]
```

Bank messages stay on the phone. Only transaction details and the budget go to the optional backup, and only the text written for AI Split goes to Gemini.

## Built with

| Part | Tools |
|---|---|
| Language | Kotlin |
| Design | Jetpack Compose, Material 3 |
| Data on the phone | Room, DataStore |
| Background work | Kotlin Coroutines |
| Login and backup | Firebase Authentication, Cloud Firestore |
| AI | Gemini through Firebase AI Logic, with App Check |

## Run it yourself

You need Android Studio, an Android phone or emulator with Android 8 or newer, and your own Firebase project.

1. Clone the repository:
   ```
   git clone https://github.com/Jigar1910/Spendwise.git
   ```
2. In Firebase, add an Android app with the package name `com.jigss.spendwise`.
3. Turn on Google login, Cloud Firestore and AI Logic. Set up App Check for AI Split.
4. Download `google-services.json` and put it in the `app` folder. It is private, so it is not in this repository.
5. Open the project in Android Studio, sync Gradle and press Run.

<details>
<summary>Firestore security rules</summary>

```
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    match /users/{uid}/{document=**} {
      allow read, write: if request.auth != null && request.auth.uid == uid;
    }
  }
}
```

</details>

## Status and limits

- Spendwise is a working personal project. It is not on the Play Store.
- It is not connected to any bank. Detection depends on the messages your bank sends, so a payment can be missed or read wrongly.
- Cash balance, udhaar, splits, savings goals and photos are not in the online backup.
- It does not give financial advice.

## Developer

**Jigarjeet Kaur**, B.Tech Cybersecurity student at UPES, Dehradun

I started Spendwise from a problem I saw in everyday student life, and grew it into a working app. The idea, product decisions and testing on a real phone are mine, and I used AI tools for coding, design and review.

[LinkedIn](https://www.linkedin.com/in/jigarjeet-kaur-b89a88269) · [GitHub](https://github.com/Jigar1910) · [Email](mailto:kaurjigarjeet96@gmail.com)

© 2027 Jigarjeet Kaur. All rights reserved. You may read this code, but please ask before reusing it.
