"""
Blind Hub: Gmail App Password जाँचने वाली स्क्रिप्ट.
यह आपसे ईमेल और App Password पूछती है (पासवर्ड छिपा रहता है), Gmail में लॉगिन जाँचती है,
और उसी ईमेल पर एक टेस्ट संदेश भेजती है. कुछ भी किसी फ़ाइल में सहेजा नहीं जाता.
चलाने के लिए: python gmail_check.py
"""
import getpass
import smtplib
import ssl
import sys
from email.message import EmailMessage


def main():
    print("Blind Hub: Gmail जाँच")
    sender = input("1. आपका Gmail पता: ").strip()
    if "@" not in sender:
        print("ईमेल पता सही नहीं लगता.")
        return 1
    app_pw = getpass.getpass("2. Gmail App Password (16 अक्षर, दिखेगा नहीं): ").replace(" ", "")
    if len(app_pw) < 12:
        print("App Password छोटा लगता है. Google का 16 अक्षरों वाला App Password डालिए.")
        return 1
    msg = EmailMessage()
    msg["Subject"] = "Blind Hub: जाँच संदेश / test message"
    msg["From"] = sender
    msg["To"] = sender
    msg.set_content(
        "नमस्ते, यह Blind Hub का जाँच संदेश है. ईमेल सही चल रहा है.\n\n"
        "Hello, this is a Blind Hub test message. Email is working.\n\n"
        "Blind Indian Tech Support (BITS)\n"
        "सावधान: BITS कभी आपका पासवर्ड नहीं माँगेगा।\n"
    )
    try:
        ctx = ssl.create_default_context()
        with smtplib.SMTP_SSL("smtp.gmail.com", 465, context=ctx, timeout=30) as s:
            s.login(sender, app_pw)
            s.send_message(msg)
    except smtplib.SMTPAuthenticationError:
        print("लॉगिन नहीं हुआ. ईमेल या App Password जाँचिए (सामान्य Gmail पासवर्ड नहीं चलेगा).")
        return 1
    except Exception as e:
        print("ईमेल नहीं जा पाया. इंटरनेट या सेटिंग जाँचिए.")
        return 1
    print("सफल! जाँच ईमेल आपके Gmail में आ गया होगा.")
    print("अब Render में SUPPORT_EMAIL और SUPPORT_APP_PASSWORD डालिए (यह स्क्रिप्ट कुछ सहेजती नहीं).")
    return 0


if __name__ == "__main__":
    sys.exit(main())
