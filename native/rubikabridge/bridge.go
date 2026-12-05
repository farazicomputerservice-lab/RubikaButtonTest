package rubikabridge

import (
	"context"
	"fmt"
	"os"
	"regexp"
	"strings"
	"sync"
	"time"

	"github.com/AbolfazlZarei-dev/ParsRubika-bot-go/v4/account"
	"github.com/AbolfazlZarei-dev/ParsRubika-bot-go/v4/account/listeners"
	"github.com/AbolfazlZarei-dev/ParsRubika-bot-go/v4/account/matchers"
	"github.com/AbolfazlZarei-dev/ParsRubika-bot-go/v4/events"
)

// Client is a small gomobile-compatible bridge around the Rubika user-account
// client. It deliberately exposes only strings and simple methods to Java.
type Client struct {
	mu              sync.RWMutex
	acc             *account.Account
	ctx             context.Context
	cancel          context.CancelFunc
	ready           bool
	started         map[string]bool
	events          chan string
	codes           chan string
	closed          bool
	motionListening bool
	phone           string
}

var botGUIDPattern = regexp.MustCompile(`b0[A-Za-z0-9]{12,}`)

// CreateClient creates a bridge instance.
func CreateClient() *Client {
	return &Client{
		events:  make(chan string, 32),
		codes:   make(chan string, 2),
		started: make(map[string]bool),
	}
}

func (c *Client) pushEvent(value string) {
	select {
	case c.events <- value:
	default:
		// Keep the newest state event if the UI has been paused.
		select {
		case <-c.events:
		default:
		}
		select {
		case c.events <- value:
		default:
		}
	}
}

// BeginLogin starts or restores a user-account session. The session is stored
// at the exact .bin path inside Android's private app files directory.
func (c *Client) BeginLogin(phone, sessionPath string) {
	if strings.TrimSpace(phone) == "" || strings.TrimSpace(sessionPath) == "" {
		c.pushEvent("LOGIN_ERROR|شماره یا مسیر نشست خالی است.")
		return
	}

	c.mu.Lock()
	if c.closed {
		c.mu.Unlock()
		c.pushEvent("LOGIN_ERROR|برنامه باید دوباره باز شود.")
		return
	}
	if c.cancel != nil {
		c.cancel()
	}
	ctx, cancel := context.WithCancel(context.Background())
	c.ctx = ctx
	c.cancel = cancel
	c.ready = false
	c.started = make(map[string]bool)
	c.motionListening = false
	c.mu.Unlock()

	// The Android layer supplies a stable filename ending in .bin, so the
	// FileStore uses this exact private path on every launch.
	hasSession := false
	if info, statErr := os.Stat(sessionPath); statErr == nil && info.Size() > 0 {
		hasSession = true
	}
	if hasSession {
		c.pushEvent("SESSION_RESTORE")
	} else {
		c.pushEvent("SESSION_FIRST_LOGIN")
	}

	acc, err := account.New(
		account.WithPhoneNumber(phone),
		account.WithFileSession(sessionPath),
		account.WithCodeProvider(func(ctx context.Context, hint string) (string, error) {
			c.pushEvent("PROMPT|" + hint)
			select {
			case code := <-c.codes:
				if strings.TrimSpace(code) == "" {
					return "", fmt.Errorf("کد یا رمز خالی است")
				}
				return strings.TrimSpace(code), nil
			case <-ctx.Done():
				return "", ctx.Err()
			}
		}),
	)
	if err != nil {
		c.pushEvent("LOGIN_ERROR|" + err.Error())
		return
	}

	c.mu.Lock()
	c.acc = acc
	c.phone = phone
	c.mu.Unlock()

	go func() {
		c.pushEvent("LOGIN_WORKING")
		if err := acc.Start(ctx, phone); err != nil {
			c.mu.Lock()
			c.ready = false
			c.mu.Unlock()
			c.pushEvent("LOGIN_ERROR|" + err.Error())
			return
		}
		c.mu.Lock()
		c.ready = true
		c.mu.Unlock()
		c.pushEvent("LOGIN_OK")
		if info, statErr := os.Stat(sessionPath); statErr == nil && info.Size() > 0 {
			c.pushEvent(fmt.Sprintf("SESSION_SAVED|%d", info.Size()))
		} else {
			c.pushEvent("SESSION_SAVE_WARNING|ورود موفق بود، اما فایل نشست روی حافظه ذخیره نشد.")
		}
	}()
}

// NextEvent blocks until the native layer has a state or login prompt event.
func (c *Client) NextEvent() string {
	return <-c.events
}

// SubmitCode sends the SMS verification code or two-step password to the
// active login flow. It is never sent to this app's developer.
func (c *Client) SubmitCode(value string) {
	select {
	case c.codes <- strings.TrimSpace(value):
	default:
		c.pushEvent("LOGIN_ERROR|درخواست کد قبلی هنوز در حال پردازش است.")
	}
}

func (c *Client) accountReady() (*account.Account, error) {
	c.mu.RLock()
	defer c.mu.RUnlock()
	if !c.ready || c.acc == nil {
		return nil, fmt.Errorf("ابتدا اتصال حساب روبیکا را انجام بده")
	}
	return c.acc, nil
}

func extractBotGUID(raw string) string {
	return botGUIDPattern.FindString(raw)
}

func (c *Client) resolveBotGUID(ctx context.Context, acc *account.Account, target string) (string, error) {
	target = strings.TrimSpace(target)

	if strings.HasPrefix(target, "b0") {
		return target, nil
	}

	target = strings.TrimPrefix(target, "@")
	if target == "" {
		return "", fmt.Errorf("نام کاربری ربات وارد نشده است")
	}

	event, usernameErr := acc.GetObjectByUsername(ctx, target)
	if usernameErr == nil && event != nil {
		guid := extractBotGUID(event.JSON(""))
		if guid != "" {
			return guid, nil
		}
	}

	searchEvent, searchErr := acc.SearchGlobalChats(ctx, target)
	if searchErr == nil && searchEvent != nil {
		guid := extractBotGUID(searchEvent.JSON(""))
		if guid != "" {
			return guid, nil
		}
	}

	if usernameErr != nil && searchErr != nil {
		return "", fmt.Errorf("جستجوی نام کاربری ناموفق بود: %v؛ جستجوی سراسری هم ناموفق بود: %w", usernameErr, searchErr)
	}

	return "", fmt.Errorf("ربات با نام کاربری %s پیدا نشد؛ لطفاً نام کاربری یا GUID را بررسی کن", target)
}

// SendMessage sends a message to a bot through the signed-in user's account.
// An empty return value means success; otherwise it contains a readable error.
func (c *Client) SendMessage(target, message string) string {
	acc, err := c.accountReady()
	if err != nil {
		return err.Error()
	}
	ctx, cancel := context.WithTimeout(context.Background(), 35*time.Second)
	defer cancel()

	guid, err := c.resolveBotGUID(ctx, acc, target)
	if err != nil {
		return err.Error()
	}

	if _, err := acc.GetBotInfo(ctx, guid); err != nil {
		return "بررسی شناسه ربات ناموفق بود: " + err.Error()
	}

	c.mu.Lock()
	started := c.started[guid]
	c.mu.Unlock()
	if !started {
		if _, err := acc.StartBotByGUID(ctx, guid); err != nil {
			return "شروع گفتگوی ربات ناموفق بود: " + err.Error()
		}
		c.mu.Lock()
		c.started[guid] = true
		c.mu.Unlock()
	}

	if _, err := acc.SendMessage(ctx, guid, message); err != nil {
		return "ارسال پیام ناموفق بود: " + err.Error()
	}
	return ""
}

// StartMotionMonitor listens for PIR markers sent by the Wemos bot in the
// bot conversation. The Wemos sends PIR|ON and PIR|OFF messages; these are
// normal bot replies visible to the signed-in account.
func (c *Client) StartMotionMonitor(target string) string {
	acc, err := c.accountReady()
	if err != nil {
		return err.Error()
	}

	c.mu.RLock()
	ctx := c.ctx
	alreadyListening := c.motionListening
	phone := c.phone
	c.mu.RUnlock()
	if alreadyListening {
		return ""
	}
	if ctx == nil {
		return "نشست روبیکا آماده نیست."
	}

	guid, err := c.resolveBotGUID(ctx, acc, target)
	if err != nil {
		return err.Error()
	}
	if _, err := acc.GetBotInfo(ctx, guid); err != nil {
		return "بررسی ربات برای پایش سنسور ناموفق بود: " + err.Error()
	}

	// Register before starting the WebSocket loop. Messages{} matches every
	// MessageUpdates event; the callback narrows it to this bot and PIR markers.
	acc.AddListener(func(_ context.Context, event *events.Event) error {
		if event == nil {
			return nil
		}

		// Read text from the supported message accessors. The JSON fallback
		// handles bot-originated message updates wrapped by the server.
		messageText := strings.TrimSpace(event.Text())
		if messageText == "" {
			if message := event.Message(); message != nil {
				messageText = strings.TrimSpace(message.Text())
				if messageText == "" {
					messageText = strings.TrimSpace(message.Str("text", "message_text"))
				}
			}
		}
		if messageText == "" {
			messageText = event.Str("text", "message_text")
		}
		if messageText == "" {
			messageText = event.JSON("")
		}

		marker := ""
		for _, candidate := range []string{"PIR|ON", "PIR|OFF", "PIR|WAIT"} {
			if strings.Contains(messageText, candidate) {
				marker = candidate
				break
			}
		}
		if marker == "" {
			return nil
		}

		chatGUID := strings.TrimSpace(event.ObjectGUID())
		authorGUID := strings.TrimSpace(event.AuthorGUID())
		if chatGUID != guid && authorGUID != guid {
			// Do not silently drop explicit PIR status updates when the server
			// reports a different GUID shape for bot-authored private messages.
			c.pushEvent("MOTION_DEBUG|پیام PIR دریافت شد؛ شناسه گفت‌وگو با شناسه ربات متفاوت بود، اما وضعیت ثبت شد.")
		}

		switch marker {
		case "PIR|ON":
			c.pushEvent("MOTION_ON")
		case "PIR|OFF":
			c.pushEvent("MOTION_OFF")
		case "PIR|WAIT":
			c.pushEvent("MOTION_WAIT")
		}
		return nil
	}, listeners.NewMessages(matchers.NewIsText("MessageUpdates")))

	c.mu.Lock()
	if c.motionListening {
		c.mu.Unlock()
		return ""
	}
	c.motionListening = true
	c.mu.Unlock()

	// Listen is the account WebSocket loop. Keep it alive for the lifetime of
	// the service, and reopen the account socket with its saved session if the
	// library reports a disconnect or a transient network error.
	go c.listenMotionLoop(ctx, acc, phone, guid)

	// Ask the Wemos for its current PIR state after the listener is registered.
	time.Sleep(500 * time.Millisecond)
	if sendErr := c.SendMessage(target, "STATUS"); sendErr != "" {
		c.pushEvent("MOTION_ERROR|درخواست وضعیت سنسور از Wemos ناموفق بود: " + sendErr)
	}
	return ""
}

func (c *Client) listenMotionLoop(ctx context.Context, acc *account.Account, phone, guid string) {
	backoff := 2 * time.Second
	for {
		listenErr := acc.Listen(ctx)
		if ctx.Err() != nil {
			c.mu.Lock()
			c.motionListening = false
			c.mu.Unlock()
			return
		}

		if listenErr != nil {
			c.pushEvent("MOTION_ERROR|ارتباط زنده روبیکا قطع شد؛ تلاش برای اتصال مجدد: " + listenErr.Error())
		} else {
			c.pushEvent("MOTION_ERROR|کانال زنده روبیکا بسته شد؛ تلاش برای اتصال مجدد...")
		}

		timer := time.NewTimer(backoff)
		select {
		case <-ctx.Done():
			if !timer.Stop() {
				<-timer.C
			}
			c.mu.Lock()
			c.motionListening = false
			c.mu.Unlock()
			return
		case <-timer.C:
		}

		if err := acc.Start(ctx, phone); err != nil {
			c.pushEvent("MOTION_ERROR|بازیابی نشست/اتصال روبیکا ناموفق بود: " + err.Error())
			if backoff < 30*time.Second {
				backoff *= 2
				if backoff > 30*time.Second {
					backoff = 30 * time.Second
				}
			}
			continue
		}

		backoff = 2 * time.Second
		c.pushEvent("SYNC_LISTENING")
		// STATUS re-synchronizes the current sensor state after every reconnect.
		if _, err := acc.SendMessage(ctx, guid, "STATUS"); err != nil {
			c.pushEvent("MOTION_ERROR|اتصال برگشت، اما دریافت وضعیت PIR ناموفق بود: " + err.Error())
		}
	}
}

// Close releases the user-account session and wakes the UI event thread.
func (c *Client) Close() {
	c.mu.Lock()
	if c.closed {
		c.mu.Unlock()
		return
	}
	c.closed = true
	if c.cancel != nil {
		c.cancel()
	}
	acc := c.acc
	c.ready = false
	c.motionListening = false
	c.mu.Unlock()
	if acc != nil {
		_ = acc.Close()
	}
	c.pushEvent("CLOSED")
}
