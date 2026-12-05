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

// BeginLogin starts a user-account session. The encrypted JSON session file is
// stored in the app-private files directory with the supplied passphrase.
func (c *Client) BeginLogin(phone, sessionPath, passphrase string) {
	if strings.TrimSpace(phone) == "" || strings.TrimSpace(sessionPath) == "" || passphrase == "" {
		c.pushEvent("LOGIN_ERROR|شماره، مسیر نشست یا کلید امن خالی است.")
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

	// FileStore appends .bin when the supplied name does not already end
	// with .bin. Check both forms so the UI reports restore accurately.
	hasSession := false
	for _, candidate := range []string{sessionPath, sessionPath + ".bin"} {
		if info, statErr := os.Stat(candidate); statErr == nil && info.Size() > 0 {
			hasSession = true
			break
		}
	}
	if hasSession {
		c.pushEvent("SESSION_RESTORE")
	} else {
		c.pushEvent("SESSION_FIRST_LOGIN")
	}

	acc, err := account.New(
		account.WithPhoneNumber(phone),
		account.WithFileSessionPassphrase(sessionPath, passphrase),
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

	acc.AddListener(func(_ context.Context, event *events.Event) error {
		if event == nil {
			return nil
		}

		// Accept only updates belonging to the configured bot conversation.
		// Depending on the Rubika update shape, the bot GUID can appear as
		// either the chat GUID or the message author GUID.
		if event.ObjectGUID() != guid && event.AuthorGUID() != guid {
			return nil
		}

		messageText := strings.TrimSpace(event.Text())
		switch {
		case strings.HasPrefix(messageText, "PIR|ON"):
			c.pushEvent("MOTION_ON")
		case strings.HasPrefix(messageText, "PIR|OFF"):
			c.pushEvent("MOTION_OFF")
		case strings.HasPrefix(messageText, "PIR|WAIT"):
			c.pushEvent("MOTION_WAIT")
		}
		return nil
	}, listeners.Messages{})

	c.mu.Lock()
	if c.motionListening {
		c.mu.Unlock()
		return ""
	}
	c.motionListening = true
	c.mu.Unlock()

	go func() {
		if listenErr := acc.Listen(ctx); listenErr != nil && ctx.Err() == nil {
			c.mu.Lock()
			c.motionListening = false
			c.mu.Unlock()
			c.pushEvent("MOTION_ERROR|" + listenErr.Error())
		}
	}()

	// Ask the Wemos for its current PIR state after the listener is registered.
	time.Sleep(500 * time.Millisecond)
	if sendErr := c.SendMessage(target, "STATUS"); sendErr != "" {
		c.pushEvent("MOTION_ERROR|درخواست وضعیت سنسور از Wemos ناموفق بود: " + sendErr)
	}
	return ""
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
