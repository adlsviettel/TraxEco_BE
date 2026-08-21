import smtplib
from email.mime.text import MIMEText
from email.mime.multipart import MIMEMultipart

def send_test_mail():
    smtp_server = "pro36.emailserver.vn"
    port = 587
    sender = "pcr.de03@allianceone.com.vn"
    password = "!@X0cK_Pr[HKUC5V"
    
    to_email = "tu.ci@allianceone.com.vn"
    cc_email = "thanh-it@allianceone.com.vn"
    
    msg = MIMEMultipart()
    msg['From'] = sender
    msg['To'] = to_email
    msg['Cc'] = cc_email
    msg['Subject'] = "[TraxEco] Test Email Configuration (SMTP 587)"
    
    body = "Hello,\n\nThis is a test email sent to verify SMTP settings for TraxEco system."
    msg.attach(MIMEText(body, 'plain'))
    
    try:
        print(f"Connecting to {smtp_server}:{port}...")
        server = smtplib.SMTP(smtp_server, port, timeout=10)
        server.set_debuglevel(1)
        server.ehlo()
        server.starttls()
        server.ehlo()
        print("Logging in...")
        server.login(sender, password)
        print("Sending email...")
        server.sendmail(sender, [to_email, cc_email], msg.as_string())
        server.quit()
        print("Email sent successfully!")
    except Exception as e:
        print(f"Failed to send email: {e}")

if __name__ == "__main__":
    send_test_mail()
