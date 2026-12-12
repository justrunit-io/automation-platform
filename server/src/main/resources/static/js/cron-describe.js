/**
 * Client-side English descriptions for Spring 6-field cron
 * (second minute hour day-of-month month day-of-week).
 * Also accepts classic 5-field cron (minute hour day month weekday).
 *
 * No network calls — pure browser JS for schedule forms and lists.
 */
(function (global) {
  'use strict';

  var DOW = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'];
  var DOW_ALT = { SUN: 0, MON: 1, TUE: 2, WED: 3, THU: 4, FRI: 5, SAT: 6 };
  var MON = ['January', 'February', 'March', 'April', 'May', 'June',
    'July', 'August', 'September', 'October', 'November', 'December'];
  var MON_ALT = {
    JAN: 1, FEB: 2, MAR: 3, APR: 4, MAY: 5, JUN: 6,
    JUL: 7, AUG: 8, SEP: 9, OCT: 10, NOV: 11, DEC: 12
  };

  function pad2(n) {
    return (n < 10 ? '0' : '') + n;
  }

  function formatTime(h, m, s) {
    var hh = Number(h);
    var mm = Number(m);
    var ss = s === undefined || s === null || s === '*' ? 0 : Number(s);
    var ampm = hh >= 12 ? 'PM' : 'AM';
    var h12 = hh % 12;
    if (h12 === 0) h12 = 12;
    var t = h12 + ':' + pad2(mm);
    if (ss && ss !== 0) t += ':' + pad2(ss);
    return t + ' ' + ampm;
  }

  function isStar(f) {
    return f === '*' || f === '?' || f === undefined || f === '';
  }

  function isNum(f) {
    return /^\d+$/.test(f);
  }

  function parseList(field) {
    if (isStar(field)) return null;
    return field.split(',').map(function (p) { return p.trim(); }).filter(Boolean);
  }

  function describePart(field, unit, unitPlural, names, nameOffset) {
    if (isStar(field)) return null;

    // step: */N or base/N
    var stepMatch = field.match(/^(\*|\d+|\d+-\d+)\/(\d+)$/);
    if (stepMatch) {
      var every = Number(stepMatch[2]);
      var base = stepMatch[1];
      if (base === '*') {
        return every === 1 ? ('every ' + unit) : ('every ' + every + ' ' + unitPlural);
      }
      if (isNum(base)) {
        return 'every ' + every + ' ' + unitPlural + ' starting at ' + labelValue(base, names, nameOffset);
      }
      var range = base.split('-');
      return 'every ' + every + ' ' + unitPlural + ' from ' +
        labelValue(range[0], names, nameOffset) + ' through ' + labelValue(range[1], names, nameOffset);
    }

    // range: A-B
    var rangeMatch = field.match(/^(\d+|[A-Za-z]+)-(\d+|[A-Za-z]+)$/);
    if (rangeMatch) {
      return 'from ' + labelValue(rangeMatch[1], names, nameOffset) +
        ' through ' + labelValue(rangeMatch[2], names, nameOffset);
    }

    // list: 1,2,3
    if (field.indexOf(',') >= 0) {
      var parts = field.split(',').map(function (p) {
        return labelValue(p.trim(), names, nameOffset);
      });
      if (parts.length === 1) return parts[0];
      if (parts.length === 2) return parts[0] + ' and ' + parts[1];
      return parts.slice(0, -1).join(', ') + ', and ' + parts[parts.length - 1];
    }

    if (isNum(field) || /^[A-Za-z]+$/.test(field)) {
      return labelValue(field, names, nameOffset);
    }

    return field;
  }

  function labelValue(raw, names, nameOffset) {
    var key = String(raw).toUpperCase();
    if (names && nameOffset === 0 && DOW_ALT[key] !== undefined) {
      return DOW[DOW_ALT[key]];
    }
    if (names && nameOffset === 1 && MON_ALT[key] !== undefined) {
      return MON[MON_ALT[key] - 1];
    }
    if (names && isNum(raw)) {
      var n = Number(raw);
      var idx = n - (nameOffset || 0);
      if (names[idx] !== undefined) return names[idx];
      // Spring may use 0-7 for Sunday
      if (names === DOW && (n === 0 || n === 7)) return 'Sunday';
      if (names === DOW && n >= 1 && n <= 6) return DOW[n];
    }
    return String(raw);
  }

  function ordinal(n) {
    var v = Number(n);
    var s = ['th', 'st', 'nd', 'rd'];
    var v100 = v % 100;
    return v + (s[(v100 - 20) % 10] || s[v100] || s[0]);
  }

  /**
   * @param {string} expression
   * @returns {{ ok: boolean, text: string }}
   */
  function describeCron(expression) {
    if (expression == null) {
      return { ok: false, text: 'Enter a cron expression' };
    }
    var expr = String(expression).trim().replace(/\s+/g, ' ');
    if (!expr) {
      return { ok: false, text: 'Enter a cron expression' };
    }
    if (expr.toUpperCase().indexOf('L') >= 0 || expr.indexOf('#') >= 0 || expr.indexOf('W') >= 0) {
      // partial support note for advanced Quartz tokens Spring may not fully use
    }

    var fields = expr.split(' ');
    var sec, min, hour, dom, month, dow;

    if (fields.length === 6) {
      sec = fields[0];
      min = fields[1];
      hour = fields[2];
      dom = fields[3];
      month = fields[4];
      dow = fields[5];
    } else if (fields.length === 5) {
      sec = '0';
      min = fields[0];
      hour = fields[1];
      dom = fields[2];
      month = fields[3];
      dow = fields[4];
    } else {
      return {
        ok: false,
        text: 'Expected 6 fields (sec min hour day month weekday) or 5 fields — got ' + fields.length
      };
    }

    // Validate crude tokens
    for (var i = 0; i < fields.length; i++) {
      if (!/^[\d*,\-/?A-Za-z#LW]+$/.test(fields[i])) {
        return { ok: false, text: 'Invalid characters in cron field: ' + fields[i] };
      }
    }

    try {
      var text = buildDescription(sec, min, hour, dom, month, dow);
      return { ok: true, text: text };
    } catch (e) {
      return { ok: false, text: 'Could not interpret this cron expression' };
    }
  }

  function buildDescription(sec, min, hour, dom, month, dow) {
    var parts = [];

    // Time of day patterns
    var timePart = describeTime(sec, min, hour);
    parts.push(timePart);

    // Day of week / day of month
    var dayPart = describeDays(dom, dow);
    // Skip redundant "every day" when the time phrase already implies continuous cadence
    var timeIsCadence = /every (second|minute|hour)/i.test(timePart);
    if (dayPart && !(timeIsCadence && dayPart === 'every day')) {
      parts.push(dayPart);
    } else if (dayPart && timeIsCadence && dayPart === 'every day') {
      // e.g. "Every 5 minutes" is enough; still add non-default month below
    } else if (dayPart) {
      parts.push(dayPart);
    }

    // Month
    if (!isStar(month)) {
      var monthPart = describePart(month, 'month', 'months', MON, 1);
      if (monthPart) {
        parts.push('in ' + monthPart);
      }
    }

    var sentence = parts.join(' ');
    // Capitalize first letter
    sentence = sentence.charAt(0).toUpperCase() + sentence.slice(1);
    if (!/[.!?]$/.test(sentence)) sentence += '.';
    return sentence;
  }

  function describeTime(sec, min, hour) {
    // every N seconds
    if (isStar(min) && isStar(hour) && sec.indexOf('/') >= 0) {
      var sm = sec.match(/^\*\/(\d+)$/) || sec.match(/^0\/(\d+)$/);
      if (sm) {
        var sn = Number(sm[1]);
        return sn === 1 ? 'every second' : ('every ' + sn + ' seconds');
      }
    }

    // every N minutes: 0 */N * * * * or */N for min with sec 0
    if ((sec === '0' || isStar(sec) || isNum(sec)) && min.indexOf('/') >= 0 && isStar(hour)) {
      var mm = min.match(/^\*\/(\d+)$/) || min.match(/^0\/(\d+)$/) || min.match(/^(\d+)\/(\d+)$/);
      if (mm) {
        var every = Number(mm[mm.length - 1]);
        var atSec = isNum(sec) ? Number(sec) : 0;
        var base = 'every ' + every + ' minute' + (every === 1 ? '' : 's');
        if (atSec > 0) base += ' at second ' + atSec;
        return base;
      }
    }

    // every minute: 0 * * * * *
    if ((sec === '0' || sec === '*') && min === '*' && isStar(hour)) {
      return 'every minute';
    }

    // every hour at minute M: 0 M * * * *
    if ((isNum(sec) || sec === '0') && isNum(min) && isStar(hour)) {
      var m = Number(min);
      if (m === 0) return 'every hour on the hour';
      return 'every hour at ' + m + ' minute' + (m === 1 ? '' : 's') + ' past the hour';
    }

    // every N hours: 0 0 */N * * *
    if ((sec === '0' || isNum(sec)) && (min === '0' || isNum(min)) && hour.indexOf('/') >= 0) {
      var hm = hour.match(/^\*\/(\d+)$/);
      if (hm) {
        var he = Number(hm[1]);
        return 'every ' + he + ' hour' + (he === 1 ? '' : 's') +
          ' at ' + pad2(Number(min || 0)) + ':' + pad2(Number(sec || 0));
      }
    }

    // specific hour(s) and minute(s)
    if (isNum(hour) && isNum(min) && (isNum(sec) || sec === '0' || isStar(sec))) {
      return 'at ' + formatTime(hour, min, isStar(sec) ? 0 : sec);
    }

    // list of hours: 0 0 9,17 * * *
    if (hour.indexOf(',') >= 0 && isNum(min) && (isNum(sec) || sec === '0')) {
      var hours = hour.split(',').map(function (h) {
        return formatTime(h.trim(), min, sec);
      });
      return 'at ' + joinEnglish(hours);
    }

    // range of hours: 0 0 9-17 * * *
    if (hour.indexOf('-') >= 0 && hour.indexOf('/') < 0 && isNum(min)) {
      var hr = hour.split('-');
      return 'every hour from ' + formatTime(hr[0], min, sec) + ' through ' + formatTime(hr[1], min, sec);
    }

    // generic fallbacks
    var bits = [];
    var sDesc = describePart(sec, 'second', 'seconds', null, 0);
    var mDesc = describePart(min, 'minute', 'minutes', null, 0);
    var hDesc = describePart(hour, 'hour', 'hours', null, 0);

    if (sDesc && !isStar(sec) && sec !== '0') bits.push(sDesc + (sec.indexOf('/') >= 0 ? '' : ' second(s)'));
    if (mDesc && !isStar(min)) {
      if (min.indexOf('/') >= 0) bits.push(mDesc);
      else if (isNum(min)) bits.push('at minute ' + min);
      else bits.push('minutes ' + mDesc);
    }
    if (hDesc && !isStar(hour)) {
      if (hour.indexOf('/') >= 0) bits.push(hDesc);
      else if (isNum(hour) && isNum(min)) bits.push('at ' + formatTime(hour, min, sec));
      else bits.push('hours ' + hDesc);
    }

    if (bits.length === 0) return 'on a custom time pattern (' + [sec, min, hour].join(' ') + ')';
    return bits.join(', ');
  }

  function describeDays(dom, dow) {
    var domStar = isStar(dom);
    var dowStar = isStar(dow);

    if (domStar && dowStar) return 'every day';

    if (!dowStar && domStar) {
      var d = describePart(dow, 'day', 'days', DOW, 0);
      if (dow.indexOf('/') >= 0) return d;
      // describePart already returns "from X through Y" for ranges
      if (dow.indexOf('-') >= 0 && dow.indexOf('/') < 0) return d;
      if (dow.indexOf(',') >= 0) return 'on ' + d;
      return 'on ' + d + 's';
    }

    if (!domStar && dowStar) {
      if (isNum(dom)) return 'on the ' + ordinal(dom) + ' of the month';
      var dm = describePart(dom, 'day', 'days', null, 0);
      if (dom.indexOf('/') >= 0) return dm + ' of the month';
      return 'on day-of-month ' + dm;
    }

    // both specified (Spring: both can constrain)
    var a = !domStar ? (isNum(dom) ? ('the ' + ordinal(dom) + ' of the month') : ('day-of-month ' + dom)) : null;
    var b = !dowStar ? describePart(dow, 'day', 'days', DOW, 0) : null;
    if (a && b) return 'on ' + a + ' and on ' + b;
    return a || b;
  }

  function joinEnglish(items) {
    if (items.length === 1) return items[0];
    if (items.length === 2) return items[0] + ' and ' + items[1];
    return items.slice(0, -1).join(', ') + ', and ' + items[items.length - 1];
  }

  /**
   * Wire inputs / display nodes.
   * - input[data-cron-input] → updates nearest [data-cron-desc] or #id from data-cron-desc-for
   * - [data-cron-expression] elements get description injected into [data-cron-desc] sibling/child
   */
  function bindAll(root) {
    root = root || document;

    root.querySelectorAll('[data-cron-input]').forEach(function (input) {
      var target = findDescTarget(input);
      if (!target) return;

      function refresh() {
        var result = describeCron(input.value);
        target.textContent = result.text;
        target.classList.toggle('cron-desc-ok', result.ok);
        target.classList.toggle('cron-desc-bad', !result.ok);
        target.setAttribute('data-ok', result.ok ? 'true' : 'false');
      }

      input.addEventListener('input', refresh);
      input.addEventListener('change', refresh);
      refresh();
    });

    root.querySelectorAll('[data-cron-expression]').forEach(function (el) {
      var expr = el.getAttribute('data-cron-expression') || el.textContent;
      var target = el.parentElement && el.parentElement.querySelector('[data-cron-desc]');
      if (!target) {
        target = document.createElement('div');
        target.className = 'cron-desc cron-desc-ok';
        target.setAttribute('data-cron-desc', '');
        el.insertAdjacentElement('afterend', target);
      }
      var result = describeCron(expr);
      target.textContent = result.text;
      target.classList.toggle('cron-desc-ok', result.ok);
      target.classList.toggle('cron-desc-bad', !result.ok);
    });
  }

  function findDescTarget(input) {
    var id = input.getAttribute('data-cron-desc-for');
    if (id) {
      return document.getElementById(id);
    }
    var wrap = input.closest('.cron-field') || input.parentElement;
    if (wrap) {
      return wrap.querySelector('[data-cron-desc]');
    }
    return null;
  }

  global.CronDescribe = {
    describe: describeCron,
    bindAll: bindAll
  };

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', function () { bindAll(document); });
  } else {
    bindAll(document);
  }
})(typeof window !== 'undefined' ? window : this);
