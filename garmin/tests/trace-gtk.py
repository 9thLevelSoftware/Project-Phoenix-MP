"""GDB-only observer for the Linux x86-64 simulator; no inferior calls."""
import gdb


class TextProbe(gdb.Breakpoint):
    def __init__(self, symbol, register):
        super().__init__(symbol, internal=True)
        self.symbol = symbol
        self.register = register

    def text(self, register):
        address = int(gdb.parse_and_eval('$' + register))
        data = bytearray()
        for offset in range(256):
            byte = bytes(gdb.selected_inferior().read_memory(address + offset, 1))
            if byte == b'\0':
                break
            data.extend(byte)
        return bytes(data)

    def stop(self):
        try:
            text = self.text(self.register)
            # Only dereference a variadic argument for this exact GTK format.
            if self.symbol == 'gtk_message_dialog_new' and text == b'%s':
                text = self.text('r9')
            print('GTK %s %r' % (self.symbol, text), flush=True)
        except gdb.error as error:
            print('GTK read failed: %r' % str(error), flush=True)
        return False


gdb.execute('set breakpoint pending on')
for symbol, register in [('gtk_window_set_title', 'rsi'),
                         ('gtk_label_set_text', 'rsi'),
                         ('gtk_label_set_markup', 'rsi'),
                         ('gtk_message_dialog_new', 'r8')]:
    TextProbe(symbol, register)
