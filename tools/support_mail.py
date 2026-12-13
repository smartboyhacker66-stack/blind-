"""
Blind Hub: पुष्टि ईमेल भेजने की स्क्रिप्ट (एक बार चलाकर भेजने के लिए).
आप से सिर्फ़ तीन चीज़ें माँगी जाएँगी: भेजने वाला ईमेल, ऐप पासवर्ड (छिपा हुआ), और प्राप्तकर्ता का ईमेल.
पासवर्ड कहीं सहेजा नहीं जाता. Gmail के लिए "ऐप पासवर्ड" लगेगा (Google खाता > सुरक्षा > ऐप पासवर्ड).
"""
import smtplib
import getpass
import ssl
from email.message import EmailMessage

SUPPORT = "bits.headquarter505@gmail.com"


def build(sender, to, name, purchase):
    msg = EmailMessage()
    msg["Subject"] = "Blind Hub: खरीद की पुष्टि / Purchase confirmation"
    msg["From"] = f"Blind Indian Tech Support (BITS) <{sender}>"
    msg["To"] = to
    body = (
        f"नमस्ते {name},\n\n"
        f"आपकी खरीद की पुष्टि हो गई है: {purchase}.\n"
        f"कोई सवाल हो तो {SUPPORT} पर लिखें।\n\n"
        "Hello {name}, your purchase is confirmed. Write to " + SUPPORT + " for help.\n\n"
        "Blind Indian Tech Support (BITS)\n"
        "सावधान: BITS कभी आपका पासवर्ड नहीं माँगेगा।\n"
    )
    msg.set_content(body)
    return msg


def main():
    print("Blind Hub पुष्टि ईमेल भेजने वाली स्क्रिप्ट")
    sender = input("भेजने वाला ईमेल (Gmail): ").strip()
    app_pw = getpass.getpass("ऐप पासवर्ड (दिखेगा नहीं, लिखकर Enter दबाएँ): ").replace(" ", "")
    to = input("प्राप्तकर्ता का ईमेल: ").strip()
    name = input("खिलाड़ी का नाम: ").strip() or "दोस्त"
    purchase = input("क्या ख़रीदा गया (जैसे VIP सुपर बाइक): ").strip() or "गेम खरीद"
    msg = build(sender, to, name, purchase)
    ctx = ssl.create_default_context()
    with smtplib.SMTP_SSL("smtp.gmail.com", 465, context=ctx, timeout=30) as s:
        s.login(sender, app_pw)
        s.send_message(msg)
    print("ईमेल भेज दिया गया.")


if __name__ == "__main__":
    main()
