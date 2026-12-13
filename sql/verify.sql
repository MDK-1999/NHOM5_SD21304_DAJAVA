-- Read-only reconciliation. Every failures column is expected to be 0.
SET NOCOUNT ON;
DECLARE @issues TABLE(check_id VARCHAR(25),failures BIGINT);
INSERT @issues VALUES
 ('ORDER_TOTAL',(SELECT COUNT_BIG(*) FROM dbo.bills o WHERE o.total<>COALESCE(
   (SELECT SUM(CONVERT(BIGINT,oi.unit_price)*oi.quantity) FROM dbo.bill_details oi WHERE oi.order_id=o.id),0))),
 ('INVOICE_TOTAL_STATUS',(SELECT COUNT_BIG(*) FROM dbo.Invoices i JOIN dbo.bills o ON o.id=i.order_id
   WHERE i.total<>o.total OR o.status NOT IN ('accepted','preparing','ready','served'))),
 ('NEGATIVE_STOCK',(SELECT COUNT_BIG(*) FROM
   (SELECT ingredient_id FROM dbo.StockMoves GROUP BY ingredient_id HAVING SUM(quantity)<0) x)),
 ('PICKUP_OVERBOOKED',(SELECT COUNT_BIG(*) FROM
   (SELECT s.id FROM dbo.PickupSlots s JOIN dbo.bills o ON o.slot_id=s.id
        AND (o.status<>'cancelled' OR EXISTS(SELECT 1 FROM dbo.PickupDispositions d WHERE d.order_id=o.id))
    GROUP BY s.id,s.capacity HAVING COUNT_BIG(*)>s.capacity) x)),
 ('FK_NOT_TRUSTED',(SELECT COUNT_BIG(*) FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1)),
 ('EVENT_STATUS',(SELECT COUNT_BIG(*) FROM dbo.bills o CROSS APPLY(
   SELECT TOP(1) to_status FROM dbo.OrderStatusEvents e WHERE e.order_id=o.id ORDER BY e.id DESC) event
   WHERE event.to_status<>o.status)),
 ('SESSION_CLOSED_UNFINISHED',(SELECT COUNT_BIG(*) FROM dbo.TableSessions s
   JOIN dbo.bills o ON o.session_id=s.id LEFT JOIN dbo.Invoices i ON i.order_id=o.id
   WHERE s.closed_at IS NOT NULL AND o.status<>'cancelled' AND (o.status<>'served' OR i.id IS NULL))),
 ('SESSION_DUPLICATE_OPEN',(SELECT COUNT_BIG(*) FROM
   (SELECT table_id FROM dbo.TableSessions WHERE closed_at IS NULL GROUP BY table_id HAVING COUNT(*)>1) x)),
 ('SESSION_TABLE_MISMATCH',(SELECT COUNT_BIG(*) FROM dbo.bills o JOIN dbo.TableSessions s ON s.id=o.session_id
   WHERE o.table_id<>s.table_id OR o.table_id IS NULL)),
 ('RECEIPT_BALANCE',(SELECT COUNT_BIG(*) FROM dbo.bills o
   CROSS APPLY(SELECT SUM(CONVERT(bigint,p.amount)) amount,COUNT(DISTINCT p.method) methods
       FROM dbo.PaymentReceipts p WHERE p.order_id=o.id) r
   LEFT JOIN dbo.Invoices i ON i.order_id=o.id
   WHERE r.amount IS NOT NULL AND (o.status<>'served' OR r.amount>o.total OR r.methods<>1
       OR (r.amount=o.total AND i.id IS NULL) OR (r.amount<o.total AND i.id IS NOT NULL)))),
 ('WASTE_ON_UNSOLD_PICKUP',(SELECT COUNT_BIG(*) FROM dbo.PickupDispositions d JOIN dbo.bills o ON o.id=d.order_id
   WHERE o.channel<>'pickup' OR o.status<>'cancelled'
       OR EXISTS(SELECT 1 FROM dbo.ReceivedPayments p WHERE p.order_id=o.id))),
 ('CHECKOUT_ORDER_SESSION',(SELECT COUNT_BIG(*) FROM dbo.TableSessions s JOIN dbo.bills o ON o.id=s.checkout_order_id
   WHERE o.session_id<>s.id OR o.session_id IS NULL OR o.channel<>'table'));
SELECT * FROM @issues ORDER BY check_id;
IF EXISTS(SELECT 1 FROM @issues WHERE failures<>0) THROW 50202,'RECONCILIATION_FAILED',1;
