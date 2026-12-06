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
	mu               sync.RWMutex
	acc              *account.Account
	ctx              context.Context
	cancel           context.CancelFunc
	ready            bool
	started          map[string]bool
	events           chan string
	codes            chan string
	closed           bool
	motionListening  bool
	lastMotionMarker string
	lastPCStates     map[string]string
	lastPCPower      map[string]string
	phone            string
}

var botGUIDPattern = regexp.MustCompile(`b0[A-Za-z0-9]{12,}`)
var pirMarkerPattern = regexp.MustCompile(`(?i)PIR\s*\|\s*(ON|OFF|WAIT)`)
var pcStatusPattern = regexp.MustCompile(`(?i)PCSTATE\s*\|\s*(LAPTOP_LENOVO|LENOVO_PC|HP_PC)\s*\|\s*(ONLINE|OFFLINE)`)
var pcPowerPattern = regexp.MustCompile(`(?i)PC_POWER\s*\|\s*(LAPTOP_LENOVO|LENOVO_PC|HP_PC)\s*\|\s*(SHUTDOWN_SCHEDULED|SHUTDOWN_CANCELLED|ERROR)(?:\s*\|\s*([^\r\n]+))?`)

// CreateClient creates a bridge instance.
func CreateClient() *Client {
	return &Client{
		events:       make(chan string, 32),
		codes:        make(chan string, 2),
		started:      make(map[string]bool),
		lastPCStates: make(map[string]string),
		lastPCPower:  make(map[string]string),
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
	c.lastMotionMarker = ""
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

	// Register a listener for every message update, not only updates that the
	// library classifies as plain text. Bot API messages can have a different
	// nested shape; the callback inspects both the Event and its raw JSON.
	acc.AddListener(func(_ context.Context, event *events.Event) error {
		if event == nil {
			return nil
		}

		messageText := strings.TrimSpace(event.Text())
		if message := event.Message(); message != nil {
			if messageText == "" {
				messageText = strings.TrimSpace(message.Text())
			}
			if messageText == "" {
				messageText = strings.TrimSpace(message.Str("text", "message_text"))
			}
			if messageText == "" {
				messageText = message.JSON("")
			}
		}
		if messageText == "" {
			messageText = strings.TrimSpace(event.Str("text", "message_text"))
		}
		if messageText == "" {
			messageText = event.JSON("")
		}

		rawEvent := event.JSON("")
		if !c.emitPIRMarker(messageText) {
			// The complete update may contain the text in a nested block not
			// covered by Event.Text(). This fallback searches the raw payload.
			c.emitPIRMarker(rawEvent)
		}
		if !c.emitPCStatusMarkers(messageText) {
			c.emitPCStatusMarkers(rawEvent)
		}
		if !c.emitPCPowerMarkers(messageText) {
			c.emitPCPowerMarkers(rawEvent)
		}
		return nil
	}, listeners.NewMessages(nil))

	c.mu.Lock()
	if c.motionListening {
		c.mu.Unlock()
		return ""
	}
	c.motionListening = true
	c.lastMotionMarker = ""
	c.mu.Unlock()

	// Keep the live WebSocket listener. Some Rubika Bot API messages do not
	// reliably surface as account MessageUpdates on every client session, so
	// also poll the same bot conversation's history as a reliable fallback.
	go c.listenMotionLoop(ctx, acc, phone, guid)

	// Ask the Wemos for its current PIR state after both receivers are ready.
	time.Sleep(500 * time.Millisecond)
	if sendErr := c.SendMessage(target, "STATUS"); sendErr != "" {
		c.pushEvent("MOTION_ERROR|درخواست وضعیت سنسور از Wemos ناموفق بود: " + sendErr)
	}
	go c.pollMotionHistory(ctx, acc, guid)
	c.pushEvent("MOTION_DEBUG|دریافت هشدار از تاریخچه گفت‌وگوی ربات نیز فعال شد؛ همگام‌سازی هر ۴ ثانیه انجام می‌شود.")
	return ""
}

// emitPIRMarker finds a machine-readable PIR marker in an update or history
// payload and emits it once per state transition. It returns true when a
// marker was found, even if that state was already emitted by the other path.
func (c *Client) emitPIRMarker(raw string) bool {
	match := pirMarkerPattern.FindStringSubmatch(raw)
	if len(match) < 2 {
		return false
	}
	marker := strings.ToUpper(match[1])

	c.mu.Lock()
	if marker == c.lastMotionMarker {
		c.mu.Unlock()
		return true
	}
	c.lastMotionMarker = marker
	c.mu.Unlock()

	switch marker {
	case "ON":
		c.pushEvent("MOTION_ON")
	case "OFF":
		c.pushEvent("MOTION_OFF")
	case "WAIT":
		c.pushEvent("MOTION_WAIT")
	}
	return true
}

// emitPCStatusMarkers extracts the newest status for each monitored device.
// Rubika chat history is newest-first, so the first match per device wins.
func (c *Client) emitPCStatusMarkers(raw string) bool {
	matches := pcStatusPattern.FindAllStringSubmatch(raw, -1)
	if len(matches) == 0 {
		return false
	}
	seen := make(map[string]bool)
	for _, match := range matches {
		if len(match) < 3 {
			continue
		}
		id := strings.ToUpper(match[1])
		state := strings.ToUpper(match[2])
		if seen[id] {
			continue
		}
		seen[id] = true
		c.mu.Lock()
		previous := c.lastPCStates[id]
		if c.lastPCStates == nil {
			c.lastPCStates = make(map[string]string)
		}
		c.lastPCStates[id] = state
		c.mu.Unlock()
		if previous != state {
			c.pushEvent("PC_STATUS|" + id + "|" + state)
		}
	}
	return true
}

// emitPCPowerMarkers turns Wemos acknowledgements from Windows agents into UI events.
// Repeated history reads are de-duplicated by device and last power action.
func (c *Client) emitPCPowerMarkers(raw string) bool {
	matches := pcPowerPattern.FindAllStringSubmatch(raw, -1)
	if len(matches) == 0 {
		return false
	}
	seen := make(map[string]bool)
	for _, match := range matches {
		if len(match) < 3 {
			continue
		}
		id := strings.ToUpper(match[1])
		if seen[id] {
			continue
		}
		seen[id] = true
		action := strings.ToUpper(match[2])
		detail := ""
		if len(match) >= 4 {
			detail = strings.TrimSpace(match[3])
		}
		key := action + "|" + detail
		c.mu.Lock()
		previous := c.lastPCPower[id]
		if c.lastPCPower == nil {
			c.lastPCPower = make(map[string]string)
		}
		c.lastPCPower[id] = key
		c.mu.Unlock()
		if previous != key {
			c.pushEvent("PC_POWER|" + id + "|" + action + "|" + detail)
		}
	}
	return true
}

// pollMotionHistory reads the most recent messages from the bot conversation.
// GetChatHistory returns newest-first, so the first PIR marker represents the
// latest known sensor state. The WebSocket path remains active in parallel.
func (c *Client) pollMotionHistory(ctx context.Context, acc *account.Account, guid string) {
	ticker := time.NewTicker(4 * time.Second)
	defer ticker.Stop()
	firstCheck := true
	lastError := ""

	for {
		requestCtx, cancel := context.WithTimeout(ctx, 12*time.Second)
		history, err := acc.GetChatHistory(requestCtx, guid, "", 20)
		cancel()

		if err != nil {
			errorText := err.Error()
			if errorText != lastError {
				c.pushEvent("MOTION_DEBUG|خواندن تاریخچه گفت‌وگوی ربات ناموفق بود: " + errorText)
				lastError = errorText
			}
		} else if history != nil {
			lastError = ""
			raw := history.JSON("")
			foundPIR := c.emitPIRMarker(raw)
			foundPC := c.emitPCStatusMarkers(raw)
			foundPower := c.emitPCPowerMarkers(raw)
			if !foundPIR && !foundPC && !foundPower && firstCheck {
				c.pushEvent("MOTION_DEBUG|تاریخچه دریافت شد؛ هنوز نشانگر وضعیت PIR یا رایانه‌ها در پیام‌ها پیدا نشد.")
			}
		}
		firstCheck = false

		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
		}
	}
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
